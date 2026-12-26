// Plays Opus while it arrives (see OpusStream), on a WebM made here like YouTube's: a test signal
// encoded with Apple's Opus encoder, in clusters of SimpleBlocks after the head and an index.
// The progressive parser finds the same packets as the whole-file one, whatever the pieces; the
// PCM decoded piece by piece is the PCM of the whole-file conversion (to Apple Lossless); the
// first half second is ready after the first kilobytes; a prepared stream stops after its first
// range and carries on when resumed; on a slow line a song never waits in silence; and AVPlayer opens the stream through the resource loader
// (its length, before all of it is in, and a seek), where it can play here.
// Run from the repository root: bash Tools/OpusStreamCheck/run.sh
import AVFoundation
import Foundation

var failures = 0
func expect(_ condition: Bool, _ message: String) {
    print(condition ? "ok   \(message)" : "FAIL \(message)")
    if !condition { failures += 1 }
}

final class Flag: @unchecked Sendable {
    var value = false
}

func format(_ value: Double, _ digits: Int = 1) -> String { String(format: "%.\(digits)f", value) }
func milliseconds(_ seconds: TimeInterval) -> String { "\(Int((seconds * 1000).rounded())) ms" }

let seconds = 12.0
let frames = Int(seconds * rate)

func samples(of url: URL) -> [Int16]? {
    guard let file = try? AVAudioFile(forReading: url),
          let buffer = AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: AVAudioFrameCount(file.length)),
          (try? file.read(into: buffer)) != nil, let data = buffer.floatChannelData else { return nil }
    let channels = Int(file.processingFormat.channelCount)
    var out = [Int16](repeating: 0, count: Int(buffer.frameLength) * channels)
    for frame in 0..<Int(buffer.frameLength) {
        for channel in 0..<channels {
            out[frame * channels + channel] = Int16(max(-32_768, min(32_767, (data[channel][frame] * 32_768).rounded())))
        }
    }
    return out
}

final class Counter: @unchecked Sendable {
    private let lock = NSLock()
    private var value = 0
    var count: Int { lock.withLock { value } }
    func add() { lock.withLock { value += 1 } }
}

@main
struct OpusStreamCheck {
    static func main() async {
        let folder = FileManager.default.temporaryDirectory.appending(path: "opus-stream-\(UUID().uuidString)")
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: folder) }

        guard let encoded = encode(signal(seconds)), encoded.packets.count > 500 else {
            expect(false, "Apple's Opus encoder made the test signal")
            exit(1)
        }
        let file = webm(encoded.packets, preSkip: encoded.preSkip, duration: seconds)
        print("     test file: \(encoded.packets.count) packets, pre-skip \(encoded.preSkip), \(file.count / 1024) KB")

        // The progressive parser finds the whole-file parser's packets, whatever the pieces.
        let whole = try? WebMDemuxer.opusTrack(in: file)
        for size in [1, 7, 333, 4_096, 65_536, 1 << 20] {
            var parser = WebMStreamParser()
            var packets: [Data] = []
            var offset = 0
            var failed = false
            while offset < file.count {
                let end = min(file.count, offset + size)
                guard let found = try? parser.append(file.subdata(in: offset..<end)) else {
                    failed = true
                    break
                }
                packets += found.map(\.data)
                offset = end
            }
            expect(!failed && packets == whole?.packets && parser.head.preSkip == encoded.preSkip
                   && abs((parser.head.duration ?? 0) - seconds) < 0.001 && parser.consumed == file.count,
                   "pieces of \(size) bytes: the same \(packets.count) packets, pre-skip and length")
        }
        var notWebM = WebMStreamParser()
        expect((try? notWebM.append(Data("RIFF\u{0}\u{0}\u{0}\u{0}WAVE".utf8))) == nil, "a file that isn't WebM is refused")

        // The whole-file conversion (as up to 1.15), the reference.
        let webmURL = folder.appending(path: "test.webm")
        let reference = folder.appending(path: "reference.m4a")
        try? file.write(to: webmURL)
        do {
            try OpusPipeline.transcode(webm: webmURL, to: reference)
        } catch {
            expect(false, "whole-file conversion (\(error))")
        }
        let expected = samples(of: reference) ?? []

        // Piece by piece: the same PCM, the first half second after a few kilobytes.
        for chunk in [997, 16_384] {
            let destination = folder.appending(path: "stream-\(chunk).caf")
            let stream = OpusStream(source: .local(file, chunk: chunk), destination: destination, duration: nil,
                                    firstRange: 64 << 10)
            stream.start()
            do {
                try await stream.waitForAudio(seconds: 0.5)
                let timing = stream.timing
                let first = (timing.firstAudio ?? 0) - (timing.started ?? 0)
                let url = try await stream.completedFile()
                let got = samples(of: url) ?? []
                let frames = min(got.count, expected.count)
                var worst = 0
                for index in 0..<frames { worst = max(worst, abs(Int(got[index]) - Int(expected[index]))) }
                expect(url == destination && abs(got.count - expected.count) <= 2 * 960 && frames > Int(rate) && worst <= 2,
                       "pieces of \(chunk) bytes: the PCM of the whole-file conversion (\(got.count / 2) frames, "
                       + "\(expected.count / 2) expected, largest difference \(worst)), first audio after \(milliseconds(first))")
            } catch {
                expect(false, "pieces of \(chunk) bytes: decoded (\(error))")
            }
        }

        // Prepared: only the first range, then the rest once resumed.
        let prepared = OpusStream(source: .local(file, chunk: 4_096), destination: nil, duration: nil, firstRange: 64 << 10)
        prepared.start(prepareOnly: true)
        try? await prepared.waitForAudio(seconds: 1)
        try? await Task.sleep(for: .milliseconds(300))
        let early = prepared.decodedSeconds
        prepared.resume()
        let finished = try? await prepared.completedFile()
        // The first range holds about its share of the song's length (the test file is ~110 KB).
        let share = seconds * Double(64 << 10) / Double(file.count)
        expect(abs(early - share) < 1.5 && early < seconds - 1 && finished != nil && prepared.decodedSeconds > seconds - 0.1,
               "prepared: \(format(early)) s decoded from the first range (\(format(share)) s in it), "
               + "all \(format(prepared.decodedSeconds)) s once resumed")
        if let finished { try? FileManager.default.removeItem(at: finished) }

        // Seaglass's own engine reads the song while it arrives, from its start and from a place not in yet:
        // the samples of the finished file, waited for where they aren't there.
        for start in [0, Int(8 * rate)] {
            let arriving = OpusStream(source: .local(file, chunk: 2_048, pace: 0.005), destination: nil, duration: nil,
                                      firstRange: 64 << 10)
            arriving.start()
            let read = await withCheckedContinuation { (continuation: CheckedContinuation<(frames: [Int16], early: Bool)?, Never>) in
                DispatchQueue.global().async {
                    let source = EngineStreamFile(arriving)
                    var got: [Int16] = [], early = false
                    var left = [Float](repeating: 0, count: 4_096), right = left
                    do {
                        try source.seek(to: start)
                        while true {
                            let count = try source.read(&left, &right, count: 4_096)
                            if count == 0 { break }
                            if got.isEmpty { early = arriving.completedURL == nil }
                            for i in 0..<count { got += [Int16(left[i] * 32_768), Int16(right[i] * 32_768)] }
                        }
                        continuation.resume(returning: (got, early))
                    } catch {
                        continuation.resume(returning: nil)
                    }
                }
            }
            let url = try? await arriving.completedFile()
            let all = url.flatMap(samples(of:)) ?? []
            expect(read != nil && read?.early == true && all.count > 2 * start && read?.frames == Array(all.dropFirst(2 * start)),
                   "the engine reads the arriving song from \(format(Double(start) / rate)) s: \((read?.frames.count ?? 0) / 2) frames, "
                   + "the finished file's own")
            if let url { try? FileManager.default.removeItem(at: url) }
        }
        // Cancelled while the engine waits for more: it is told, and doesn't wait for ever.
        let left = OpusStream(source: .local(file, chunk: 512), destination: nil, duration: nil, firstRange: 64 << 10)
        left.start(prepareOnly: true)
        try? await left.waitForAudio(seconds: 0.2)
        let told = Flag()
        DispatchQueue.global().async { if (try? left.decoded(through: Int((seconds - 1) * rate))) == nil { told.value = true } }
        try? await Task.sleep(for: .milliseconds(100))
        left.cancel()
        for _ in 0..<100 where !told.value { try? await Task.sleep(for: .milliseconds(10)) }
        expect(told.value, "a stream cancelled while the engine waits for it lets the engine go")

        // An episode or a long song, decoded as it is heard: from its start the finished file's own samples, and
        // from any other place the same music on the same sample, with what the decoder makes of its run-up.
        let finishedURL = folder.appending(path: "stream-997.caf"), all = samples(of: finishedURL) ?? []
        let long = LongOpusStream { range in
            (file.subdata(in: min(range.lowerBound, file.count)..<min(range.upperBound, file.count)), file.count)
        }
        do {
            let index = try await long.open()
            expect(index.cues.count == 3 && abs((long.seconds ?? 0) - (seconds - Double(encoded.preSkip) / rate)) < 0.001,
                   "a long stream's index: \(index.cues.count) places, \(format(long.seconds ?? 0, 3)) s")
        } catch {
            expect(false, "a long stream opens (\(error))")
        }
        for start in [0, 1, 47_999, 240_100, Int(7.3 * rate), Int(11.5 * rate)] {
            let read = await withCheckedContinuation { (continuation: CheckedContinuation<[Int16], Never>) in
                DispatchQueue.global().async {
                    let source = EngineLongFile(long) { try OpusPacketDecoder(channels: $0, preSkip: $1, framesPerPacket: $2) }
                    var got: [Int16] = []
                    var left = [Float](repeating: 0, count: 4_096), right = left
                    try? source.seek(to: start)
                    while let count = try? source.read(&left, &right, count: 4_096), count > 0 {
                        for i in 0..<count { got += [Int16(left[i] * 32_768), Int16(right[i] * 32_768)] }
                    }
                    continuation.resume(returning: got)
                }
            }
            let expected = all.dropFirst(2 * start)
            let worst = zip(read, expected).reduce(0) { max($0, abs(Int($1.0) - Int($1.1))) }
            expect(read.count == expected.count && worst <= (start == 0 ? 0 : 60),
                   "from \(format(Double(start) / rate, 3)) s: \(read.count / 2) of \(expected.count / 2) frames, at most \(worst) of 32768 off")
        }
        long.cancel()

        // The same from the network, in ranges, by an address that has expired and is asked for again once.
        let server = Process(), port = Pipe()
        server.executableURL = URL(fileURLWithPath: "/usr/bin/env")
        server.arguments = ["python3", "Tools/OpusStreamCheck/ranges.py", webmURL.path]
        server.standardOutput = port
        try? server.run()
        let address = "http://127.0.0.1:" + (String(data: port.fileHandleForReading.availableData, encoding: .utf8) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let renewals = Counter()
        if let expired = URL(string: address + "/expired"), let good = URL(string: address + "/file") {
            let remote = LongOpusStream.remote(expired) {
                renewals.add()
                return good
            }
            let start = Int(6.2 * rate), length = Int(rate)
            var got: [Int16] = []
            do {
                try await remote.open()
                got = await withCheckedContinuation { (continuation: CheckedContinuation<[Int16], Never>) in
                    DispatchQueue.global().async {
                        let source = EngineLongFile(remote) { try OpusPacketDecoder(channels: $0, preSkip: $1, framesPerPacket: $2) }
                        var left = [Float](repeating: 0, count: length), right = left
                        try? source.seek(to: start)
                        let count = (try? source.read(&left, &right, count: length)) ?? 0
                        continuation.resume(returning: (0..<count).flatMap { [Int16(left[$0] * 32_768), Int16(right[$0] * 32_768)] })
                    }
                }
            } catch {
                print("     \(error)")
            }
            let worst = zip(got, all.dropFirst(2 * start)).reduce(0) { max($0, abs(Int($1.0) - Int($1.1))) }
            expect(!got.isEmpty && worst <= 60 && renewals.count == 1,
                   "from the network, by an address asked for again \(renewals.count) time: \(got.count / 2) frames, at most \(worst) of 32768 off")
            remote.cancel()
        }

        // A file whose rest is refused isn't one the network lost on the way: only the first is asked for by another
        // address, or said to be unavailable.
        for (path, isRefused) in [("/file", false), ("/short", true), ("/lost", false)] {
            guard let url = URL(string: address + path) else { continue }
            let copy = folder.appending(path: "copy.webm")
            try? FileManager.default.removeItem(at: copy)
            var failure: Error?
            do { try await ChunkedDownload.fetch(url, to: copy) } catch { failure = error }
            let isWhole = (try? Data(contentsOf: copy)) == (try? Data(contentsOf: webmURL))
            expect(((failure as? URLError)?.code == .badServerResponse) == isRefused && (failure == nil) == (path == "/file") && isWhole == (path == "/file"),
                   "a download from \(path): \(failure.map { "\(($0 as NSError).code)" } ?? "the whole file")")
        }

        // YouTube now and then gives an address that serves only the first part of a song. Another one is asked
        // for, once, and the song goes on from the same byte: the file is the one an uncut address gives.
        if let cut = URL(string: address + "/cut"), let cutToo = URL(string: address + "/cut2"), let good = URL(string: address + "/file") {
            let asked = Counter()
            let resumed = OpusStream(source: .remote(cut), destination: folder.appending(path: "resumed.caf"), duration: nil,
                                     firstRange: 64 << 10, renewed: {
                                         asked.add()
                                         return good
                                     })
            resumed.start()
            let complete = (try? await resumed.completedFile()).flatMap { try? Data(contentsOf: $0) }
            expect(complete != nil && complete == (try? Data(contentsOf: finishedURL)) && asked.count == 1,
                   "a song cut off after its first part goes on by an address asked for again \(asked.count) time"
                   + (resumed.failure.map { ": \($0)" } ?? ""))

            // Cut off again, it gives up at once and says so, asking no more; what it has decoded stays.
            let again = Counter(), began = Date()
            let lost = OpusStream(source: .remote(cut), destination: nil, duration: nil, firstRange: 64 << 10, renewed: {
                again.add()
                return cutToo
            })
            lost.start()
            let gaveUp = (try? await lost.completedFile()) == nil
            expect(gaveUp && again.count == 1 && lost.decodedSeconds > 2 && Date().timeIntervalSince(began) < 2,
                   "cut off again, it gives up after \(milliseconds(Date().timeIntervalSince(began))) with \(format(lost.decodedSeconds)) s decoded, "
                   + "having asked \(again.count) time (\(lost.failure.map { "\($0)" } ?? "no error"))")

            // AVPlayer plays all there is and ends there, with no error: the app goes on in AAC (see
            // PlayerController.follow). Left to itself it would wait for the rest for ever.
            let short = OpusStream(source: .remote(cut), destination: nil, duration: nil, firstRange: 64 << 10)
            short.start()
            let item = short.makeItem()
            let player = AVPlayer(playerItem: item), ended = Flag()
            let observer = NotificationCenter.default.addObserver(forName: AVPlayerItem.didPlayToEndTimeNotification,
                                                                  object: item, queue: nil) { _ in ended.value = true }
            player.play()
            let opened = Date()
            while !ended.value, item.status != .failed, Date().timeIntervalSince(opened) < 12 { try? await Task.sleep(for: .milliseconds(20)) }
            NotificationCenter.default.removeObserver(observer)
            let stoppedAt = player.currentTime().seconds
            // Without a sound card (some build machines) AVPlayer doesn't move: then only reported.
            if stoppedAt > 0.1 || item.status == .failed {
                expect(ended.value && item.status == .readyToPlay && short.failure != nil && abs(stoppedAt - short.decodedSeconds) < 0.05,
                       "AVPlayer plays all of the \(format(short.decodedSeconds, 3)) s decoded and ends there (\(ended.value ? "ended" : "waiting") at \(format(stoppedAt, 3)) s, "
                       + "\(item.error.map { "\($0)" } ?? "no error"))")
            } else {
                print("     AVPlayer doesn't play here")
            }
            player.pause()
        }
        server.terminate()

        await slowLineChecks(encoded.packets, preSkip: encoded.preSkip, duration: seconds, folder: folder)

        // A cancelled stream gives up, and says so.
        let cancelled = OpusStream(source: .local(file, chunk: 512), destination: nil, duration: nil, firstRange: 64 << 10)
        cancelled.start(prepareOnly: true)
        try? await cancelled.waitForAudio(seconds: 0.2)
        cancelled.cancel()
        let refused = (try? await cancelled.completedFile()) == nil
        expect(refused && cancelled.failure != nil, "a cancelled stream ends with an error")

        // AVPlayer through the resource loader while the song is still arriving (2 KB every 20 ms):
        // ready, and playing, long before it is all in. Before it plays, AVFoundation reads the last
        // block of the file: there the stream serves silence at once (after the song, which the item
        // stops at), so neither container waits for the whole song.
        let padding = Double(OpusStream.tailPadding) / Double(4 * Int(rate))
        for container in [OpusStream.Container.caf, .wav] {
            let playing = OpusStream(source: .local(file, chunk: 2_048, pace: 0.02), destination: nil, duration: nil,
                                     firstRange: 64 << 10, container: container)
            playing.start()
            let item = playing.makeItem()
            let opened = Date()
            let duration = try? await item.asset.load(.duration)
            let tracks = (try? await item.asset.loadTracks(withMediaType: .audio)) ?? []
            let player = AVPlayer(playerItem: item)
            player.playImmediately(atRate: 1)
            while item.status == .unknown, Date().timeIntervalSince(opened) < 8 {
                try? await Task.sleep(for: .milliseconds(5))
            }
            let ready = Date().timeIntervalSince(opened)
            let early = playing.completedURL == nil
            print("     \(container): requests \(playing.loaderRequests.joined(separator: ", "))")
            let stop = item.forwardPlaybackEndTime.seconds
            expect(abs((duration?.seconds ?? 0) - seconds - padding) < 0.05 && abs(stop - seconds) < 0.05 && tracks.count == 1
                   && item.status == .readyToPlay && early,
                   "\(container): ready after \(milliseconds(ready)) while the song was still arriving "
                   + "(stops at \(format(stop, 3)) s, \(tracks.count) audio track, \(item.error.map { "\($0)" } ?? "no error"))")
            guard container == .caf else {
                player.pause()
                _ = try? await playing.completedFile()
                continue
            }
            try? await Task.sleep(for: .seconds(1.5))
            // Without a sound card (some build machines) AVPlayer doesn't move: then only reported.
            let moved = player.currentTime().seconds
            print("     playing: \(format(moved, 2)) s after 1.5 s (\(player.timeControlStatus == .playing ? "playing" : "not playing"))")
            let sought = await item.seek(to: CMTime(seconds: 8, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero)
            expect(sought, "seeks to 8 s in the stream")
            // Played to the end, it stops at the song's end, not in the silence after it.
            _ = try? await playing.completedFile()
            if moved > 0.5 {
                _ = await item.seek(to: CMTime(seconds: seconds - 1, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero)
                player.play()
                let ended = Date()
                let finished = Flag()
                let observer = NotificationCenter.default.addObserver(forName: AVPlayerItem.didPlayToEndTimeNotification,
                                                                      object: item, queue: nil) { _ in finished.value = true }
                while !finished.value, Date().timeIntervalSince(ended) < 4 { try? await Task.sleep(for: .milliseconds(20)) }
                NotificationCenter.default.removeObserver(observer)
                let at = player.currentTime().seconds
                expect(finished.value && abs(at - seconds) < 0.1, "the song ends at \(format(at, 3)) s, its own end (not after the silence)")
            }
            player.pause()
        }

        print(failures == 0 ? "OpusStreamCheck: all checks passed" : "OpusStreamCheck: \(failures) failed")
        exit(failures == 0 ? 0 : 1)
    }
}

import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

// An Opus song on a slow line, as a phone away from its router has one: faster than the music, but not by much. Asked for
// in several large ranges at once, each heard only once it is whole, it played its first seconds and stopped there, not
// paused and silent, while in AAC the same song went on (see StreamLead).

/// What someone who listens to a song from now on hears of it, until all of it is in.
private struct Listening {
    /// Seconds of silence, all together.
    var silent = 0.0
    /// The longest nothing new was decoded, and the longest this went without looking: what to look at when it is silent.
    var still = 0.0, late = 0.0

    init(to stream: OpusStream) async {
        var heard = 0.0, decoded = 0.0, last = ProcessInfo.processInfo.systemUptime, newest = last
        while stream.completedURL == nil, stream.failure == nil {
            try? await Task.sleep(for: .milliseconds(10))
            let now = ProcessInfo.processInfo.systemUptime, there = stream.decodedSeconds
            heard += now - last
            if heard > there {
                silent += heard - there
                heard = there
            }
            if there > decoded { (decoded, newest) = (there, now) }
            still = max(still, now - newest)
            late = max(late, now - last)
            last = now
        }
    }
}

func slowLineChecks(_ packets: [Data], preSkip: Int, duration: Double, folder: URL) async {
    // As big as a song of three minutes and a half, in the few seconds the packets last.
    let file = webm(packets, preSkip: preSkip, duration: duration, padding: 4_200_000 / packets.count)
    let url = folder.appendingPathComponent("slow.webm"), wholeURL = folder.appendingPathComponent("slow-whole.caf")
    try? file.write(to: url)
    let local = OpusStream(source: .local(file, chunk: 256 << 10), destination: wholeURL, duration: nil)
    local.start()
    guard let whole = (try? await local.completedFile()).flatMap({ try? Data(contentsOf: $0) }) else {
        return expect(false, "the song for the slow line is decoded")
    }
    let server = Process(), port = Pipe()
    server.executableURL = URL(fileURLWithPath: "/usr/bin/env")
    server.arguments = ["python3", "Tools/OpusStreamCheck/ranges.py", url.path]
    server.standardOutput = port
    try? server.run()
    defer { server.terminate() }
    let address = "http://127.0.0.1:" + (String(data: port.fileHandleForReading.availableData, encoding: .utf8) ?? "")
        .trimmingCharacters(in: .whitespacesAndNewlines)
    // Tapped, made ready before with less in, and by a line that drops now and then.
    for (path, first, isPrepared) in [("/slow", 512 << 10, false), ("/slow", 128 << 10, true), ("/drops", 512 << 10, false)] {
        guard let remote = URL(string: address + path) else { continue }
        let copy = folder.appendingPathComponent("slow-copy.caf")
        try? FileManager.default.removeItem(at: copy)
        let stream = OpusStream(source: .remote(remote), destination: copy, duration: duration, firstRange: first)
        stream.start(prepareOnly: isPrepared)
        try? await stream.waitForAudio(seconds: 0.2)
        if isPrepared {
            try? await Task.sleep(for: .milliseconds(500))
            stream.resume()
        }
        let listening = await Listening(to: stream)
        let isWhole = (try? Data(contentsOf: copy)) == whole, timing = stream.timing
        let took = (timing.completed ?? 0) - (timing.started ?? 0) - (isPrepared ? 0.5 : 0)
        expect(listening.silent < 0.4 && isWhole, "on a slow line\(path == "/drops" ? " that drops" : ""), \(first >> 10) KB in\(isPrepared ? " beforehand" : ""), "
               + "a song is silent for \(format(listening.silent, 2)) s and \(isWhole ? "comes whole" : "isn't the same")"
               + (stream.failure.map { ": \($0)" } ?? "")
               + " (\(Int(Double(file.count) / max(took, 0.001) / 1_000)) KB/s of the \(Int(Double(file.count) / duration / 1_000)) it plays at, "
               + "nothing new for \(format(listening.still, 2)) s, not looked at for \(format(listening.late, 2)) s)")
    }
}

import AVFoundation

// MARK: A test signal, encoded with Apple's Opus encoder

let rate = 48_000.0

/// `hiss` is how loud the noise is: the more, the more bytes it takes.
func signal(_ seconds: Double, hiss: Double = 0.02) -> AVAudioPCMBuffer {
    let frames = Int(seconds * rate)
    let format = AVAudioFormat(standardFormatWithSampleRate: rate, channels: 2)!
    let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(frames))!
    buffer.frameLength = AVAudioFrameCount(frames)
    var noise: UInt32 = 12_345
    for frame in 0..<frames {
        let t = Double(frame) / rate
        // A chord, a kick every half second and a little noise.
        var value = 0.2 * sin(2 * .pi * 220 * t) + 0.15 * sin(2 * .pi * 277.2 * t) + 0.1 * sin(2 * .pi * 329.6 * t)
        let beat = t.truncatingRemainder(dividingBy: 0.5)
        value += 0.5 * sin(2 * .pi * (50 + 80 * exp(-beat * 30)) * beat) * exp(-beat * 12)
        noise = noise &* 1_664_525 &+ 1_013_904_223
        value += hiss * (Double(noise >> 8) / Double(1 << 24) * 2 - 1)
        buffer.floatChannelData![0][frame] = Float(value)
        buffer.floatChannelData![1][frame] = Float(value * 0.9)
    }
    return buffer
}

func encode(_ pcm: AVAudioPCMBuffer, bitRate: Int = 128_000) -> (packets: [Data], preSkip: Int)? {
    var description = AudioStreamBasicDescription(
        mSampleRate: rate, mFormatID: kAudioFormatOpus, mFormatFlags: 0, mBytesPerPacket: 0,
        mFramesPerPacket: 960, mBytesPerFrame: 0, mChannelsPerFrame: 2, mBitsPerChannel: 0, mReserved: 0)
    guard let opus = AVAudioFormat(streamDescription: &description),
          let converter = AVAudioConverter(from: pcm.format, to: opus) else { return nil }
    converter.bitRate = bitRate
    var given = false
    var packets: [Data] = []
    while true {
        let output = AVAudioCompressedBuffer(format: opus, packetCapacity: 64,
                                             maximumPacketSize: max(1, converter.maximumOutputPacketSize))
        var error: NSError?
        let status = converter.convert(to: output, error: &error) { _, inputStatus in
            if given {
                inputStatus.pointee = .endOfStream
                return nil
            }
            given = true
            inputStatus.pointee = .haveData
            return pcm
        }
        if status == .error { return nil }
        for index in 0..<Int(output.packetCount) {
            guard let description = output.packetDescriptions?[index] else { continue }
            packets.append(Data(bytes: output.data.advanced(by: Int(description.mStartOffset)),
                                count: Int(description.mDataByteSize)))
        }
        if status == .endOfStream || (status == .inputRanDry && output.packetCount == 0) { break }
    }
    return (packets, Int(converter.primeInfo.leadingFrames))
}

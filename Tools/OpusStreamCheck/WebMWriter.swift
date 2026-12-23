import Foundation

// A WebM like YouTube's, for the checks: the head, an index and clusters of five seconds.

private func vint(_ value: Int) -> [UInt8] {
    // Eight-byte sizes: valid EBML, and simple.
    [0x01] + (0..<7).map { UInt8((value >> (8 * (6 - $0))) & 0xFF) }
}

private func element(_ id: UInt32, _ body: [UInt8]) -> [UInt8] {
    var bytes: [UInt8] = []
    var started = false
    for shift in stride(from: 24, through: 0, by: -8) {
        let byte = UInt8((id >> UInt32(shift)) & 0xFF)
        if byte != 0 || started || shift == 0 {
            bytes.append(byte)
            started = true
        }
    }
    return bytes + vint(body.count) + body
}

private func uint(_ id: UInt32, _ value: Int, bytes count: Int = 4) -> [UInt8] {
    element(id, (0..<count).map { UInt8((value >> (8 * (count - 1 - $0))) & 0xFF) })
}

/// `packets` of 20 ms. `indexed`: false for a file whose index says nothing. `late`: milliseconds the times of
/// the odd packets are off, as some files round them. `padding`: bytes that say nothing after each packet, for a bigger file.
func webm(_ packets: [Data], preSkip: Int, duration: Double, indexed: Bool = true, late: Int = 0, padding: Int = 0) -> Data {
    let ebml = element(0x1A45_DFA3, uint(0x4286, 1, bytes: 1) + uint(0x42F7, 1, bytes: 1) + uint(0x42F2, 4, bytes: 1)
                       + uint(0x42F3, 8, bytes: 1) + element(0x4282, Array("webm".utf8))
                       + uint(0x4287, 4, bytes: 1) + uint(0x4285, 2, bytes: 1))
    let info = element(0x1549_A966, uint(0x2A_D7B1, 1_000_000)
                       + element(0x4489, withUnsafeBytes(of: (duration * 1000).bitPattern.bigEndian) { Array($0) }))
    var opusHead = Array("OpusHead".utf8) + [1, 2, UInt8(preSkip & 0xFF), UInt8(preSkip >> 8)]
    opusHead += [0x80, 0xBB, 0, 0, 0, 0, 0]
    let track = element(0xAE, uint(0xD7, 1, bytes: 1) + uint(0x83, 2, bytes: 1) + element(0x86, Array("A_OPUS".utf8))
                        + element(0x63A2, opusHead))
    let tracks = element(0x1654_AE6B, track)
    var clusters: [[UInt8]] = [], times: [Int] = []
    let perCluster = 250 // five seconds
    for first in stride(from: 0, to: packets.count, by: perCluster) {
        let time = first * 20
        var body = uint(0xE7, time)
        for index in first..<min(packets.count, first + perCluster) {
            let relative = UInt16(index * 20 - time + (index % 2 == 1 ? late : 0))
            body += element(0xA3, [0x81, UInt8(relative >> 8), UInt8(relative & 0xFF), 0x80] + [UInt8](packets[index]))
            if padding > 0 { body += element(0xEC, [UInt8](repeating: 0, count: padding)) }
        }
        clusters.append(element(0x1F43_B675, body))
        times.append(time)
    }
    // Where each cluster is, counted from the segment's first child: the numbers' width is fixed, so the index
    // is as long whatever they are.
    func cues(from start: Int) -> [UInt8] {
        var offset = start
        return element(0x1C53_BB6B, zip(clusters, times).flatMap { cluster, time in
            defer { offset += cluster.count }
            return element(0xBB, uint(0xB3, time) + element(0xB7, uint(0xF7, 1, bytes: 1) + uint(0xF1, offset)))
        })
    }
    let before = info + tracks
    let index = indexed ? cues(from: before.count + cues(from: 0).count) : element(0xEC, Array(repeating: 0, count: 300))
    // The segment's size unknown, as in a stream.
    let segment: [UInt8] = [0x18, 0x53, 0x80, 0x67, 0x01, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF]
    return Data(ebml + segment + before + index + clusters.joined())
}

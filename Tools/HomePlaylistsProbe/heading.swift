import Foundation
import Vision

guard CommandLine.arguments.count == 2 else { exit(2) }

let request = VNRecognizeTextRequest()
request.recognitionLevel = .accurate
request.recognitionLanguages = ["en-US"]
let handler = VNImageRequestHandler(url: URL(fileURLWithPath: CommandLine.arguments[1]), options: [:])
try handler.perform([request])
let lines = (request.results ?? []).compactMap { observation -> (String, CGRect)? in
    guard let text = observation.topCandidates(1).first?.string.lowercased() else { return nil }
    return (text, observation.boundingBox)
}

guard let heading = lines.first(where: { $0.0 == "your playlists" }),
      let tile = lines.first(where: { $0.0.contains("harbor test") }),
      heading.1.midY > 0.60, tile.1.midY < heading.1.midY else { exit(1) }

let sectionsBelow = ["moods", "focus", "liked songs", "favorites", "quick access", "try automix"]
guard lines.allSatisfy({ line in
    !sectionsBelow.contains(line.0) || line.1.midY < heading.1.midY
}) else { exit(1) }

print("Your playlists is the first section at \(heading.1.midY); home item at \(tile.1.midY)")

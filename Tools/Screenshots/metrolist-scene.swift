import Foundation
import Vision

let arguments = CommandLine.arguments
guard arguments.count == 3 else { exit(2) }

let request = VNRecognizeTextRequest()
request.recognitionLevel = .fast
request.recognitionLanguages = ["en-US"]

let scene = arguments[1]
if scene == "player" {
    // The full player's song title is above the bottom controls and the compact player's title.
    request.regionOfInterest = CGRect(x: 0, y: 0.21, width: 1, height: 0.25)
}

let handler = VNImageRequestHandler(url: URL(fileURLWithPath: arguments[2]))
try handler.perform([request])
let text = (request.results ?? []).compactMap { $0.topCandidates(1).first?.string }.joined(separator: " ").lowercased()

let ready: Bool = switch scene {
case "home": text.contains("playlists") && text.contains("blue harbor") && text.contains("quiet days")
case "library": text.contains("library") && (text.contains("blue harbor") || text.contains("favorites"))
case "playlist": text.contains("coastal nights") && text.contains("neon coast")
case "settings": text.contains("settings") && text.contains("appearance")
case "player": text.contains("neon coast")
case "lyrics":
    ["neon sky", "water glows", "becomes a rhythm", "lead us home", "city fade", "inside this song",
     "move together", "morning come"].contains(where: text.contains)
case "room": text.contains("listen together") && text.contains("host")
case "recognition": text.contains("recogniz") && (text.contains("microphone") || text.contains("tap"))
default: false
}

exit(ready ? 0 : 1)

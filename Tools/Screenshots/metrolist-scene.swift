import Foundation
import Vision

let arguments = CommandLine.arguments
guard arguments.count == 3 else { exit(2) }

let scene = arguments[1]
let request = VNRecognizeTextRequest()
request.recognitionLevel = scene == "settings" ? .accurate : .fast
request.recognitionLanguages = ["en-US"]

let handler = VNImageRequestHandler(url: URL(fileURLWithPath: arguments[2]))
try handler.perform([request])
let text = (request.results ?? []).compactMap { $0.topCandidates(1).first?.string }.joined(separator: " ").lowercased()

let ready: Bool = switch scene {
case "home": text.contains("playlists") && text.contains("blue harbor") && text.contains("quiet days")
case "library": text.contains("library") && (text.contains("blue harbor") || text.contains("favorites"))
case "playlist": text.contains("coastal nights") && text.contains("neon coast")
case "settings": ["settings", "audio", "playback", "lyrics"].allSatisfy(text.contains)
case "player": text.contains("now playing") && text.contains("neon coast")
case "lyrics":
    ["neon sky", "water glows", "becomes a rhythm", "lead us home", "city fade", "inside this song",
     "move together", "morning come"].contains(where: text.contains)
case "room": text.contains("listen together") && text.contains("host")
case "recognition": text.contains("identify a song") && (text.contains("listen and identify") || text.contains("microphone"))
default: false
}

exit(ready ? 0 : 1)

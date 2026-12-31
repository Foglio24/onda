// touch <x> <y>: a touch on the Mac's screen, held as long as a finger's.
import ApplicationServices
import Foundation
let point = CGPoint(x: Double(CommandLine.arguments[1])!, y: Double(CommandLine.arguments[2])!)
let source = CGEventSource(stateID: .hidSystemState)
func post(_ type: CGEventType) {
    CGEvent(mouseEventSource: source, mouseType: type, mouseCursorPosition: point, mouseButton: .left)?.post(tap: .cghidEventTap)
}
print("touch at \(point), allowed \(AXIsProcessTrusted())")
post(.mouseMoved); usleep(300_000); post(.leftMouseDown); usleep(180_000); post(.leftMouseUp); usleep(200_000)

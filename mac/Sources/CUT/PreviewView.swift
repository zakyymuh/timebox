import AVFoundation
import AppKit
import SwiftUI

/// The player's picture, drawn by an AVPlayerLayer (no controls: the editor has its own).
struct PreviewView: NSViewRepresentable {
    let player: AVPlayer

    func makeNSView(context: Context) -> PlayerView {
        let view = PlayerView()
        view.playerLayer.player = player
        return view
    }

    func updateNSView(_ view: PlayerView, context: Context) {
        if view.playerLayer.player !== player { view.playerLayer.player = player }
    }

    final class PlayerView: NSView {
        let playerLayer = AVPlayerLayer()

        override init(frame: NSRect) {
            super.init(frame: frame)
            wantsLayer = true
            layer = playerLayer
            playerLayer.videoGravity = .resizeAspect
            playerLayer.backgroundColor = NSColor.black.cgColor
        }

        required init?(coder: NSCoder) { fatalError() }
    }
}

enum Palette {
    static let background = Color(hex: 0xE6E7EA)
    static let surface = Color(hex: 0xF4F4F6)
    static let accent = Color(hex: 0x5B8DEF)
    static let ink = Color(hex: 0x2A2C31)
    static let muted = Color(hex: 0x8A8D95)
}

extension Color {
    init(hex: UInt32) {
        self.init(.sRGB,
                  red: Double((hex >> 16) & 0xFF) / 255,
                  green: Double((hex >> 8) & 0xFF) / 255,
                  blue: Double(hex & 0xFF) / 255)
    }
}

/// 75_400 → "1:15.4"
func clock(_ ms: Int64) -> String {
    let tenths = max(ms, 0) / 100
    return String(format: "%d:%02d.%d", tenths / 600, (tenths / 10) % 60, tenths % 10)
}

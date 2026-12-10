// Draws the Reloj app icon (night-sky round watch, Carta celeste palette)
// and writes a 1024x1024 PNG. Usage: swift make-icon.swift out.png
import AppKit

let size: CGFloat = 1024
let out = CommandLine.arguments.count > 1 ? CommandLine.arguments[1] : "icon.png"

func color(_ hex: UInt32, _ a: CGFloat = 1) -> NSColor {
    NSColor(srgbRed: CGFloat((hex >> 16) & 0xFF) / 255, green: CGFloat((hex >> 8) & 0xFF) / 255,
            blue: CGFloat(hex & 0xFF) / 255, alpha: a)
}

let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: Int(size), pixelsHigh: Int(size),
                           bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true, isPlanar: false,
                           colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)!
NSGraphicsContext.saveGraphicsState()
NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: rep)

// macOS icon grid: 824pt rounded square centred in 1024.
let tile = NSRect(x: 100, y: 100, width: 824, height: 824)
let tilePath = NSBezierPath(roundedRect: tile, xRadius: 185, yRadius: 185)
NSGradient(starting: color(0x1B2A63), ending: color(0x050A1F))!.draw(in: tilePath, angle: -90)

// Stars on the tile.
let stars: [(CGFloat, CGFloat, CGFloat)] = [
    (190, 820, 7), (300, 870, 4), (830, 830, 6), (760, 880, 3.5), (170, 300, 4.5),
    (850, 240, 5), (230, 190, 3), (880, 520, 3.5), (150, 560, 3), (700, 170, 4),
]
color(0xE8E2C8, 0.85).setFill()
for (x, y, r) in stars { NSBezierPath(ovalIn: NSRect(x: x - r, y: y - r, width: 2 * r, height: 2 * r)).fill() }

// Watch: lugs/strap, case, dial.
let c = NSPoint(x: 512, y: 512)
color(0x0A1030).setFill()
NSBezierPath(roundedRect: NSRect(x: 412, y: 150, width: 200, height: 724), xRadius: 60, yRadius: 60).fill()

let caseR: CGFloat = 270
// Crown.
color(0xC9A55A).setFill()
NSBezierPath(roundedRect: NSRect(x: c.x + caseR - 14, y: c.y - 38, width: 50, height: 76), xRadius: 14, yRadius: 14).fill()

let caseRect = NSRect(x: c.x - caseR, y: c.y - caseR, width: 2 * caseR, height: 2 * caseR)
NSGradient(starting: color(0xF2D894), ending: color(0xB08A3E))!.draw(in: NSBezierPath(ovalIn: caseRect), angle: -60)

let dialR: CGFloat = 238
let dialRect = NSRect(x: c.x - dialR, y: c.y - dialR, width: 2 * dialR, height: 2 * dialR)
NSGradient(starting: color(0x0C1844), ending: color(0x030614))!.draw(in: NSBezierPath(ovalIn: dialRect), relativeCenterPosition: NSPoint(x: 0, y: 0.3))

// Night band arc (like the face).
let band = NSBezierPath()
band.appendArc(withCenter: c, radius: dialR - 34, startAngle: 200, endAngle: 340)
band.lineWidth = 26
band.lineCapStyle = .round
color(0x33467F).setStroke()
band.stroke()

// Hour ticks.
for i in 0..<12 {
    let a = CGFloat(i) * .pi / 6
    let long = i % 3 == 0
    let r1 = dialR - (long ? 70 : 56), r2 = dialR - 20
    let p = NSBezierPath()
    p.move(to: NSPoint(x: c.x + r1 * sin(a), y: c.y + r1 * cos(a)))
    p.line(to: NSPoint(x: c.x + r2 * sin(a), y: c.y + r2 * cos(a)))
    p.lineWidth = long ? 14 : 7
    p.lineCapStyle = .round
    color(0xE8D9A8, long ? 1 : 0.7).setStroke()
    p.stroke()
}

// Crescent moon at the top of the dial.
let m = NSPoint(x: c.x + 70, y: c.y + 105), mr: CGFloat = 40
color(0xF3E7B8).setFill()
NSBezierPath(ovalIn: NSRect(x: m.x - mr, y: m.y - mr, width: 2 * mr, height: 2 * mr)).fill()
color(0x0B1640).setFill()
NSBezierPath(ovalIn: NSRect(x: m.x - mr + 18, y: m.y - mr + 12, width: 2 * mr, height: 2 * mr)).fill()

// Hands at 10:10.
func hand(_ deg: CGFloat, _ len: CGFloat, _ w: CGFloat) {
    let a = deg * .pi / 180
    let p = NSBezierPath()
    p.move(to: c)
    p.line(to: NSPoint(x: c.x + len * sin(a), y: c.y + len * cos(a)))
    p.lineWidth = w
    p.lineCapStyle = .round
    color(0xF2D894).setStroke()
    p.stroke()
}
hand(-55, 130, 22)
hand(60, 185, 14)
color(0xF2D894).setFill()
NSBezierPath(ovalIn: NSRect(x: c.x - 20, y: c.y - 20, width: 40, height: 40)).fill()

NSGraphicsContext.restoreGraphicsState()
try! rep.representation(using: .png, properties: [:])!.write(to: URL(fileURLWithPath: out))
print("wrote \(out)")

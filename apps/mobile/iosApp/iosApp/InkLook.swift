import PencilKit

/// How a stored stroke becomes PencilKit points and back. A stored stroke has one width and a pressure per point, while
/// PencilKit keeps a size, an opacity and a nib angle at each point. Without all three a reopened stroke looks different:
/// paint and pencil turn solid, and the highlighter's chisel tip draws a thin line.
enum InkLook {
    /// How many times wider than its points' size PencilKit draws an ink (measured with one finger, iPadOS 27).
    private static func spread(_ pen: Pen) -> CGFloat {
        switch pen {
        case .highlighter: 1.5
        case .chalk, .spray: 1.62
        case .paint: 1.65
        default: 1
        }
    }

    /// PencilKit's point size for a line [width] wide, and back. The solid pens draw twice their points' size less 4, so
    /// a point of 2 draws nothing. A pencil's points grow slower than its line: the rest is its grain, thrown further to
    /// the sides. The reed is measured across its nib.
    private static func side(_ width: CGFloat, _ pen: Pen) -> CGFloat {
        pen == .pencil ? 0.706 + 0.206 * width : pen == .calligraphy ? 0.6 + 0.55 * width : solid(pen) ? width / 2 + 2 : width / spread(pen)
    }
    private static func line(_ side: CGFloat, _ pen: Pen) -> CGFloat {
        pen == .pencil ? max((side - 0.706) / 0.206, 0.5) : pen == .calligraphy ? max((side - 0.6) / 0.55, 0.1) : solid(pen) ? max(side * 2 - 4, 0.1) : side * spread(pen)
    }
    private static func solid(_ pen: Pen) -> Bool { [.pen, .gel, .fineliner, .marker, .fountain, .brushPen].contains(pen) }

    /// The width at no pressure and at full pressure, as shares of the stroke's; the pens' are Android's.
    private static func swell(_ pen: Pen) -> (low: CGFloat, high: CGFloat)? {
        switch pen {
        case .pen: (0.28, 1.45)
        case .brushPen: (0.12, 2.2)
        case .fountain, .calligraphy: (0.3, 1.65)
        default: nil
        }
    }

    /// See-through inks keep their opacity in the pressure, which is also what makes them darker on Android.
    private static func opacity(_ pen: Pen, _ pressure: CGFloat) -> CGFloat {
        switch pen {
        case .pencil, .paint: pressure * pressure
        case .chalk, .spray: min(pressure * 2, 1.5)
        default: 1
        }
    }

    /// The pressure that draws a stroke at its own width and usual darkness: what a finger writes with.
    private static func even(_ pen: Pen) -> CGFloat {
        if let swell = swell(pen) { return (1 - swell.low) / (swell.high - swell.low) }
        return pen == .pencil ? 0.6 : pen == .paint ? 0.4 : 0.5
    }

    /// PencilKit points for a stored stroke; [places] and [width] are in canvas points.
    static func points(_ places: [CGPoint], times: [TimeInterval], pressures: [Float], width: CGFloat, pen: Pen) -> [PKStrokePoint] {
        // Ink with no pressure at all comes from a device without it.
        let flat = pressures.allSatisfy { $0 <= 0 }
        // A fountain pen and a calligraphy nib keep their angle; the others turn with the line.
        let angles = pen == .fountain || pen == .brushPen || pen == .calligraphy ? places.map { _ in 0 } : nibs(places)
        return places.indices.map { index in
            let pressure = flat ? even(pen) : min(max(CGFloat(pressures[index]), 0), 1)
            let share = swell(pen).map { $0.low + ($0.high - $0.low) * pressure } ?? 1
            let side = max(Self.side(width * share, pen), 0.1)
            let size = CGSize(width: side, height: side), time = times[index], shade = opacity(pen, pressure), force = flat ? 0 : pressure
            guard pen == .pencil else {
                return PKStrokePoint(location: places[index], timeOffset: time, size: size, opacity: shade, force: force,
                                     azimuth: angles[index], altitude: .pi / 2)
            }
            if #available(iOS 27.0, *) {
                return PKStrokePoint(location: places[index], timeOffset: time, size: size, opacity: shade, force: force,
                                     azimuth: angles[index], altitude: .pi / 2, secondaryScale: 1 / side, threshold: 0,
                                     lateralJitter: max(0.585 * width - 1.434, 0))
            }
            return PKStrokePoint(location: places[index], timeOffset: time, size: size, opacity: shade, force: force,
                                 azimuth: angles[index], altitude: .pi / 2, secondaryScale: 1 / side)
        }
    }

    /// The width, in canvas points, and the pressures to store for what PencilKit drew.
    static func stored(_ points: [PKStrokePoint], transform: CGAffineTransform, pen: Pen) -> (width: CGFloat, pressures: [Float]) {
        let grown = sqrt(abs(transform.a * transform.d - transform.b * transform.c))
        let sides = points.map { line($0.size.width, pen) * grown }
        let width = max(sides.reduce(0, +) / CGFloat(max(sides.count, 1)), 0.1)
        return (width, points.indices.map { index in
            let pressure: CGFloat
            if let swell = swell(pen) { pressure = (sides[index] / width - swell.low) / (swell.high - swell.low) }
            else {
                switch pen {
                case .pencil, .paint: pressure = sqrt(max(points[index].opacity, 0))
                case .chalk, .spray: pressure = points[index].opacity / 2
                default: pressure = points[index].force > 0 ? points[index].force : even(pen)
                }
            }
            return Float(min(max(pressure, 0.01), 1))
        })
    }

    /// The nib across the line at each point. Half turns look the same, so the angle never jumps between neighbours.
    static func nibs(_ places: [CGPoint]) -> [CGFloat] {
        var last = CGFloat.pi / 2
        return places.indices.map { index in
            let from = places[max(index - 2, 0)], to = places[min(index + 2, places.count - 1)]
            guard hypot(to.x - from.x, to.y - from.y) > 0.5 else { return last }
            let across = atan2(to.y - from.y, to.x - from.x) + .pi / 2
            last = across - ((across - last) / .pi).rounded() * .pi
            return last
        }
    }
}

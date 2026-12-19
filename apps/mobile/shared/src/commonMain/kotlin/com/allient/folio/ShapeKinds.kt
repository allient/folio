package com.allient.folio

enum class ShapeKind(val label: String, val closed: Boolean = true) {
    Line("Line", false), WavyLine("Wavy line", false), Curve("Curve", false), Arrow("Arrow", false), DoubleArrow("Double arrow", false),
    Rectangle("Rectangle"), RoundedRectangle("Rounded rectangle"), Square("Square"), Parallelogram("Parallelogram"), Trapezoid("Trapezoid"),
    Triangle("Triangle"), RightTriangle("Right triangle"), Diamond("Diamond"), Pentagon("Pentagon"), Hexagon("Hexagon"),
    Ellipse("Ellipse"), Circle("Circle"), Star("Star"), Cross("Cross"),
    Cube("Cube"), Cuboid("Cuboid"), Pyramid("Pyramid"),
    Cone("Cone"), Cylinder("Cylinder"), Sphere("Sphere"),
    Capsule("Terminator"), Octagon("Octagon"), Heart("Heart"), Cloud("Cloud"), Pie("Pie"), Crescent("Crescent"), Arc("Arc", false),
    PredefinedProcess("Predefined process", false), InternalStorage("Internal storage", false), Document("Document"), ManualInput("Manual input"),
    ManualOperation("Manual operation"), OffPage("Off-page connector"), Delay("Delay"), Display("Display"),
    SummingJunction("Summing junction", false), OrJunction("Or junction", false), Merge("Merge"),
    BlockRight("Right arrow"), BlockLeft("Left arrow"), BlockUp("Up arrow"), BlockDown("Down arrow"), BlockLeftRight("Left-right arrow"),
    BlockUpDown("Up-down arrow"), BlockFourWay("Four-way arrow"), Chevron("Chevron"), HomePlate("Pentagon arrow"),
    CalloutRect("Speech bubble"), CalloutRounded("Rounded speech bubble"), CalloutOval("Oval speech bubble"), Starburst("Starburst"),
    Hemisphere("Hemisphere"), TriPrism("Triangular prism"), Frustum("Frustum"), Axes2D("Axes", false), Axes3D("3D axes", false),
    NumberGrid("Number grid", false), Angle("Angle", false), RightAngle("Right angle", false), Brace("Curly brace", false), Bracket("Bracket", false), Paren("Parenthesis", false),
    ElbowLine("Elbow connector", false), ElbowArrow("Elbow arrow connector", false), ElbowDouble("Elbow double arrow connector", false),
    SCurve("Curved connector", false), SCurveArrow("Curved arrow connector", false), SCurveDouble("Curved double arrow connector", false),
    Inheritance("Inheritance", false), Aggregation("Aggregation", false), Composition("Composition", false),
    Dimension("Dimension", false), Leader("Label line", false),
}
enum class ShapeLineStyle(val label: String) { Solid("Solid"), Dotted("Dotted"), Dashed("Dashed"), DashDot("Dash dot") }

const val MAX_NOTEBOOK_LAYERS = 10

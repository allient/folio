package com.allient.folio

/**
 * Extra search words for the stamps ([Stamps]), so people find a drawing by what it shows or is used for, not only by its
 * name: "bone" finds the fractures, "break" the same, "bedroom" the beds. The tags are English and shared by every
 * language; other languages also find a stamp through its translated name and through the CLDR keywords of the emoji it
 * is linked to ([emoji]), which the host reads in the app language.
 */
object StampTags {
    private fun tags(vararg entries: Pair<String, String>): Map<String, List<String>> =
        entries.associate { (id, words) -> id to words.split(',').map { it.trim() }.filter { it.isNotEmpty() } }

    val tags: Map<String, List<String>> = tags(
        // Medical
        "body-front" to "human, person, anatomy, outline, silhouette, patient, torso",
        "body-back" to "human, person, anatomy, outline, silhouette, patient, spine, torso",
        "lungs" to "lung, breathing, respiratory, chest, organ, pulmonary, anatomy",
        "heart" to "cardiac, cardiology, organ, anatomy, chest, pulse",
        "kidney" to "renal, organ, urinary, anatomy, nephrology",
        "tooth" to "teeth, dental, dentist, molar, mouth, oral",
        "abdomen-quadrants" to "belly, stomach, abdominal, exam, quadrant, anatomy, surgery",
        "abdomen-regions" to "belly, stomach, abdominal, exam, nine regions, anatomy, surgery",
        "alveoli" to "lung, lungs, air sacs, breathing, respiratory, gas exchange, anatomy",
        "blood-cells" to "blood, red cells, white cells, platelets, hematology, microscope, slide",
        "brain" to "head, neuro, neurology, mind, organ, anatomy, cerebral",
        "cbc-fishbone" to "blood, lab, labs, count, hemoglobin, hematology, chart",
        "lab-fishbone" to "blood, lab, labs, chemistry, electrolytes, sodium, potassium, chart",
        "cell" to "biology, nucleus, membrane, microscope, organelle, cytology",
        "ear" to "hearing, audio, auditory, head, anatomy, ent",
        "ecg-complex" to "ekg, heart, heartbeat, rhythm, pulse, cardiology, waveform, trace",
        "eye" to "vision, sight, ophthalmology, anatomy, optic, see",
        "foot" to "feet, ankle, toes, anatomy, podiatry, limb",
        "hand" to "fingers, palm, wrist, anatomy, limb, glove",
        "head" to "skull, face, anatomy, profile, brain, neck",
        "heart-chambers" to "cardiac, cardiology, ventricle, atrium, valve, organ, anatomy, blood flow",
        "heart-shape" to "love, valentine, like, favourite, symbol, romance",
        "iv-bag" to "drip, infusion, saline, fluid, hospital, drug, medicine, nursing",
        "capsule" to "pill, drug, medicine, medication, pharmacy, dose, tablet",
        "syringe" to "injection, needle, shot, vaccine, vaccination, drug, medicine, nursing",
        "knee-joint" to "bone, bones, leg, orthopedic, ligament, anatomy, patella, limb",
        "liver" to "organ, hepatic, anatomy, abdomen, digestive",
        "stomach" to "organ, gastric, digestive, abdomen, anatomy, gut",
        "neuron" to "nerve, nerves, brain, neurology, synapse, axon, cell",
        "nephron" to "kidney, renal, urine, filter, anatomy, glomerulus",
        "pedigree" to "family tree, genetics, heredity, genealogy, inheritance, gene",
        "skeleton" to "bone, bones, anatomy, skull, orthopedic, human",
        "vertebra" to "spine, backbone, bone, bones, spinal, back, orthopedic, anatomy",
        "fracture-transverse" to "bone, break, broken, orthopedic, x-ray, injury, crack, straight",
        "fracture-oblique" to "bone, break, broken, orthopedic, x-ray, injury, crack, diagonal",
        "fracture-spiral" to "bone, break, broken, orthopedic, x-ray, injury, crack, twist",
        "fracture-comminuted" to "bone, break, broken, orthopedic, x-ray, injury, crack, shattered, fragments",
        // Science
        "atom" to "physics, chemistry, electron, nucleus, proton, orbit, molecule",
        "axes-2d" to "graph, math, plot, cartesian, coordinate, chart, grid, x y",
        "axes-3d" to "graph, math, plot, cartesian, coordinate, space, x y z",
        "beaker" to "chemistry, lab, glass, liquid, flask, science, experiment",
        "benzene" to "chemistry, ring, organic, aromatic, molecule, hexagon, carbon",
        "bunsen-burner" to "chemistry, lab, flame, fire, heat, gas, science",
        "burette" to "chemistry, lab, titration, glass, liquid, measure, science",
        "concave-lens" to "optics, physics, light, glass, diverging, magnify",
        "convex-lens" to "optics, physics, light, glass, converging, magnify, magnifier",
        "cyclohexane" to "chemistry, ring, organic, molecule, hexagon, carbon, chair",
        "cyclopentane" to "chemistry, ring, organic, molecule, pentagon, carbon",
        "double-bond" to "chemistry, organic, molecule, carbon, alkene, link",
        "single-bond" to "chemistry, organic, molecule, carbon, alkane, link, line",
        "triple-bond" to "chemistry, organic, molecule, carbon, alkyne, link",
        "erlenmeyer-flask" to "chemistry, lab, glass, conical, science, experiment",
        "round-flask" to "chemistry, lab, glass, boiling, science, experiment",
        "funnel" to "chemistry, lab, filter, pour, glass, kitchen",
        "test-tube" to "chemistry, lab, glass, science, experiment, tube, sample",
        "magnet" to "physics, magnetic, field, attraction, pole, north, south",
        "prism" to "optics, physics, light, rainbow, refraction, glass, spectrum",
        "spring" to "physics, coil, hooke, force, mechanics, elastic",
        "sine-wave" to "math, trigonometry, wave, signal, oscillation, curve, graph",
        "unit-circle" to "math, trigonometry, angle, radian, sine, cosine, circle",
        "right-triangle" to "math, geometry, pythagoras, trigonometry, angle, hypotenuse",
        "lightbulb" to "idea, light, lamp, bulb, electric, invention, creative",
        "rocket" to "space, launch, spaceship, startup, fly, science",
        // Teaching
        "medal" to "award, prize, winner, reward, achievement, first place, ribbon",
        "plus-tick" to "correct, good, check, approved, positive, marking",
        "rosette" to "award, prize, badge, ribbon, reward, winner",
        "smiley" to "smile, happy, face, emoji, good, mood",
        "star" to "favourite, favorite, rating, reward, praise, mark, five points",
        "thumbs-up" to "like, good, approve, ok, great, praise, yes",
        "tick" to "check, correct, done, yes, right, mark, approved",
        "trophy" to "award, prize, winner, cup, champion, reward, first place",
        // Music
        "bass-clef" to "music, staff, f clef, notation, score, low",
        "treble-clef" to "music, staff, g clef, notation, score, high",
        "whole-note" to "music, note, semibreve, rhythm, notation, score, beat",
        "half-note" to "music, note, minim, rhythm, notation, score, beat",
        "quarter-note" to "music, note, crotchet, rhythm, notation, score, beat",
        "eighth-note" to "music, note, quaver, rhythm, notation, score, beat",
        "beamed-eighths" to "music, notes, quavers, rhythm, notation, score, beat",
        "whole-rest" to "music, silence, pause, rhythm, notation, score",
        "half-rest" to "music, silence, pause, rhythm, notation, score",
        "quarter-rest" to "music, silence, pause, rhythm, notation, score",
        "sharp" to "music, accidental, notation, score, pitch, hash",
        "flat" to "music, accidental, notation, score, pitch",
        "natural" to "music, accidental, notation, score, pitch",
        "chord-box" to "music, guitar, fret, strings, chords, diagram, ukulele",
        "repeat-sign" to "music, notation, score, repeat, bar, loop",
        "fermata" to "music, notation, score, hold, pause, bird's eye",
        "crescendo" to "music, notation, score, dynamics, louder, hairpin, volume",
        // Flowchart
        "process" to "flow, flowchart, step, action, rectangle, box, diagram, workflow",
        "terminator" to "flow, flowchart, start, end, begin, stop, oval, diagram",
        "decision" to "flow, flowchart, diamond, branch, if, yes, no, condition, diagram",
        "data" to "flow, flowchart, input, output, parallelogram, io, diagram",
        "database" to "flow, flowchart, storage, sql, cylinder, disk, data store, diagram",
        "document" to "flow, flowchart, paper, report, file, page, diagram",
        "subroutine" to "flow, flowchart, function, procedure, predefined process, diagram",
        "connector" to "flow, flowchart, junction, link, circle, join, off-page, diagram",
        "manual-input" to "flow, flowchart, keyboard, type, user input, form, diagram",
        "delay" to "flow, flowchart, wait, pause, timer, diagram",
        // Software
        "uml-class" to "uml, software, object, oop, class diagram, attributes, methods, code",
        "uml-interface" to "uml, software, object, oop, contract, lollipop, code",
        "lifeline" to "uml, sequence diagram, software, timeline, object, message",
        "actor" to "uml, use case, user, person, stick figure, software, role",
        "state" to "uml, state machine, status, rounded box, software, node",
        "initial-state" to "uml, state machine, start, begin, dot, software",
        "final-state" to "uml, state machine, end, stop, finish, software",
        "server" to "backend, computer, hosting, network, rack, infrastructure, it",
        "db-server" to "database, backend, storage, sql, hosting, network, infrastructure",
        "cloud" to "internet, hosting, aws, network, online, saas, infrastructure, weather",
        "user" to "person, account, profile, customer, people, avatar",
        "queue" to "messages, broker, line, fifo, backend, infrastructure, jobs",
        "load-balancer" to "network, traffic, backend, scaling, infrastructure, distribute, routing",
        "phone-device" to "mobile, smartphone, cell, android, ios, handset, app, screen",
        "browser-window" to "web, website, internet, page, chrome, frontend, tab",
        "api-gateway" to "backend, endpoint, rest, network, microservices, infrastructure, door",
        "cache" to "memory, redis, fast, backend, storage, speed, infrastructure",
        "container" to "docker, kubernetes, box, deploy, devops, infrastructure, package",
        // Interface
        "button" to "ui, interface, click, tap, wireframe, mockup, control, call to action",
        "text-field" to "ui, interface, input, form, textbox, wireframe, mockup, type",
        "search-bar" to "ui, interface, find, query, input, wireframe, mockup, magnifier",
        "checkbox" to "ui, interface, tick, form, select, option, wireframe, mockup",
        "radio-button" to "ui, interface, option, choice, form, select, wireframe, mockup",
        "toggle" to "ui, interface, switch, on, off, setting, wireframe, mockup",
        "slider" to "ui, interface, range, volume, setting, control, wireframe, mockup",
        "top-bar" to "ui, interface, header, app bar, navigation, title, wireframe, mockup",
        "tab-bar" to "ui, interface, bottom navigation, menu, tabs, wireframe, mockup",
        "card" to "ui, interface, tile, panel, container, wireframe, mockup",
        "image-placeholder" to "ui, interface, picture, photo, wireframe, mockup, box, cross",
        "modal-dialog" to "ui, interface, popup, window, alert, wireframe, mockup, overlay",
        "list-rows" to "ui, interface, list, items, table, wireframe, mockup, feed",
        "avatar" to "ui, interface, profile, user, picture, person, wireframe, mockup",
        "menu-icon" to "ui, interface, hamburger, navigation, drawer, three lines, wireframe",
        "search-icon" to "ui, interface, find, magnifier, magnifying glass, lens, wireframe",
        "profile-icon" to "ui, interface, user, person, account, wireframe",
        "back-icon" to "ui, interface, arrow, previous, return, navigation, wireframe",
        "close-icon" to "ui, interface, cross, dismiss, x, cancel, wireframe",
        "home-icon" to "ui, interface, house, main, start, wireframe",
        "settings-icon" to "ui, interface, gear, cog, preferences, options, wireframe",
        "ui-heart" to "ui, interface, like, favourite, favorite, love, wireframe",
        "share-icon" to "ui, interface, send, export, social, wireframe",
        "tap-gesture" to "ui, interface, touch, finger, click, press, interaction, mobile",
        "swipe-gesture" to "ui, interface, touch, finger, slide, drag, scroll, interaction, mobile, arrow",
        "pinch-gesture" to "ui, interface, touch, fingers, zoom, scale, interaction, mobile",
        "long-press-gesture" to "ui, interface, touch, finger, hold, interaction, mobile",
        "cursor-pointer" to "ui, interface, mouse, arrow, click, select, desktop",
        // Architecture
        "wall" to "floor plan, plan, building, partition, construction, room, brick, house",
        "door" to "floor plan, plan, building, entrance, swing, opening, room, house",
        "double-door" to "floor plan, plan, building, entrance, swing, opening, room, house",
        "sliding-door" to "floor plan, plan, building, entrance, opening, room, house, patio",
        "window" to "floor plan, plan, building, opening, glass, room, house",
        "stairs" to "floor plan, plan, building, steps, staircase, floor, house",
        "bed" to "floor plan, plan, bedroom, furniture, sleep, single bed, house",
        "double-bed" to "floor plan, plan, bedroom, furniture, sleep, queen, king, house",
        "sofa" to "floor plan, plan, living room, furniture, couch, seat, house",
        "armchair" to "floor plan, plan, living room, furniture, chair, seat, house",
        "dining-table" to "floor plan, plan, dining room, furniture, kitchen, eat, house",
        "desk" to "floor plan, plan, office, furniture, study, work, table, house",
        "sink" to "floor plan, plan, kitchen, bathroom, basin, washbasin, plumbing, house",
        "bathtub" to "floor plan, plan, bathroom, bath, plumbing, house, tub",
        "shower" to "floor plan, plan, bathroom, bath, plumbing, house, water",
        "toilet" to "floor plan, plan, bathroom, wc, restroom, lavatory, plumbing, house",
        "kitchen-hob" to "floor plan, plan, kitchen, stove, cooker, burners, cooking, house",
        "fridge" to "floor plan, plan, kitchen, refrigerator, appliance, house, cold",
        "north-arrow" to "plan, site, map, compass, direction, orientation, drawing",
        "scale-bar" to "plan, map, ruler, measure, drawing, distance, graphic scale",
        "section-marker" to "plan, cut line, drawing, elevation, detail, building, annotation",
        "level-marker" to "plan, elevation, height, drawing, building, annotation, datum",
        "tree-plan" to "landscape, garden, plant, site, park, top view, drawing",
        "tree-elevation" to "landscape, garden, plant, site, park, side view, drawing",
        "person-elevation" to "scale figure, human, people, drawing, side view, drawing",
        "car-plan" to "vehicle, parking, site, top view, drawing, auto, driveway",
        // Circuits
        "resistor" to "electronics, electrical, circuit, ohm, schematic, resistance, component",
        "capacitor" to "electronics, electrical, circuit, farad, schematic, charge, component",
        "polarized-capacitor" to "electronics, electrical, circuit, electrolytic, farad, schematic, component",
        "inductor" to "electronics, electrical, circuit, coil, henry, schematic, component",
        "diode" to "electronics, electrical, circuit, rectifier, schematic, semiconductor, component",
        "led" to "electronics, electrical, circuit, light, diode, schematic, lamp, component",
        "zener-diode" to "electronics, electrical, circuit, voltage regulator, schematic, semiconductor, component",
        "npn-transistor" to "electronics, electrical, circuit, switch, amplifier, schematic, semiconductor, bjt",
        "pnp-transistor" to "electronics, electrical, circuit, switch, amplifier, schematic, semiconductor, bjt",
        "ground" to "electronics, electrical, circuit, earth, schematic, zero volts, component",
        "battery" to "electronics, electrical, circuit, cell, power, dc, schematic, component",
        "dc-source" to "electronics, electrical, circuit, power, supply, voltage, schematic, component",
        "ac-source" to "electronics, electrical, circuit, power, supply, voltage, sine, schematic, component",
        "switch" to "electronics, electrical, circuit, on, off, open, close, schematic, component",
        "push-button" to "electronics, electrical, circuit, press, momentary, schematic, component",
        "lamp" to "electronics, electrical, circuit, bulb, light, schematic, component",
        "fuse" to "electronics, electrical, circuit, protection, safety, schematic, component",
        "op-amp" to "electronics, electrical, circuit, amplifier, operational, schematic, component",
        "and-gate" to "electronics, logic, digital, boolean, circuit, schematic, gate",
        "or-gate" to "electronics, logic, digital, boolean, circuit, schematic, gate",
        "not-gate" to "electronics, logic, digital, boolean, circuit, inverter, schematic, gate",
        "nand-gate" to "electronics, logic, digital, boolean, circuit, schematic, gate",
        "nor-gate" to "electronics, logic, digital, boolean, circuit, schematic, gate",
        "xor-gate" to "electronics, logic, digital, boolean, circuit, schematic, gate",
        "voltmeter" to "electronics, electrical, circuit, voltage, measure, meter, schematic, component",
        "ammeter" to "electronics, electrical, circuit, current, amps, measure, meter, schematic, component",
    )

    /**
     * Emoji whose CLDR keywords also describe a stamp, so a word in the app language ("hueso", "骨头") finds it. Only where
     * an emoji really fits; the host looks the keywords up per language.
     */
    val emoji: Map<String, List<String>> = mapOf(
        "body-front" to emptyList<String>(), "body-back" to emptyList<String>(),
        "lungs" to listOf("🫁"), "heart" to listOf("🫀"), "heart-chambers" to listOf("🫀"), "tooth" to listOf("🦷"),
        "brain" to listOf("🧠"), "eye" to listOf("👁"), "ear" to listOf("👂"), "foot" to emptyList<String>(), "hand" to emptyList<String>(),
        "blood-cells" to listOf("🩸"), "capsule" to listOf("💊"), "syringe" to listOf("💉"), "iv-bag" to listOf("💉"),
        "skeleton" to listOf("🦴"), "vertebra" to listOf("🦴"), "knee-joint" to listOf("🦴"),
        "fracture-transverse" to listOf("🦴"), "fracture-oblique" to listOf("🦴"), "fracture-spiral" to listOf("🦴"), "fracture-comminuted" to listOf("🦴"),
        "pedigree" to listOf("🧬"), "cell" to listOf("🧬", "🔬"), "neuron" to listOf("🧠"),
        "test-tube" to listOf("🧪"), "erlenmeyer-flask" to listOf("🧪"), "round-flask" to listOf("🧪"), "beaker" to listOf("🧪"),
        "magnet" to listOf("🧲"), "lightbulb" to listOf("💡"), "rocket" to listOf("🚀"),
        "heart-shape" to listOf("❤"), "ui-heart" to listOf("❤"), "star" to listOf("⭐"), "trophy" to listOf("🏆"), "medal" to emptyList<String>(),
        "smiley" to listOf("😀"), "thumbs-up" to listOf("👍"),
        "bass-clef" to listOf("🎵"), "treble-clef" to listOf("🎵"), "whole-note" to listOf("🎵"), "half-note" to listOf("🎵"),
        "quarter-note" to listOf("🎵"), "eighth-note" to listOf("🎵"), "beamed-eighths" to listOf("🎶"), "chord-box" to listOf("🎸"),
        "cloud" to listOf("☁"), "lamp" to listOf("💡"), "led" to listOf("💡"), "battery" to listOf("🔋"),
        "right-triangle" to listOf("📐"), "scale-bar" to listOf("📏"),
        "door" to listOf("🚪"), "double-door" to listOf("🚪"), "sliding-door" to listOf("🚪"),
        "bed" to listOf("🛏"), "double-bed" to listOf("🛏"), "sofa" to listOf("🛋"), "toilet" to listOf("🚽"), "shower" to listOf("🚿"),
        "bathtub" to listOf("🛁"), "car-plan" to listOf("🚗"), "tree-plan" to listOf("🌳"), "tree-elevation" to listOf("🌳"),
        "phone-device" to listOf("📱"), "user" to emptyList<String>(), "avatar" to emptyList<String>(), "profile-icon" to emptyList<String>(), "actor" to emptyList<String>(),
        "database" to listOf("🗄"), "db-server" to listOf("🗄"), "document" to listOf("📄"), "search-icon" to listOf("🔍"), "search-bar" to listOf("🔍"),
        "settings-icon" to listOf("⚙"), "share-icon" to emptyList<String>(),
    )

    /** The words that describe [id] besides its name: its English tags. */
    fun tagsOf(id: String): List<String> = tags[id].orEmpty()

    /** The emoji linked to [id]. */
    fun emojiOf(id: String): List<String> = emoji[id].orEmpty()
}

/**
 * How well a stamp matches [query], or null when it does not. 0 when every word is found in the name words
 * ([nameTexts]: translated name, group name, id words); 1 when the tag words ([tagTexts]: English tags and the emoji
 * keywords) are needed too. A match needs every query word to start a word of the texts it uses.
 */
fun stampMatchRank(query: String, nameTexts: List<String>, tagTexts: List<String>): Int? = when {
    matchesAll(query, nameTexts) -> 0
    matchesAll(query, nameTexts + tagTexts) -> 1
    else -> null
}

/** [stamps] that match [query] in their original order, those matching by name before those matching only by tags. */
fun <T> rankStampMatches(query: String, stamps: List<T>, nameTexts: (T) -> List<String>, tagTexts: (T) -> List<String>): List<T> {
    val ranked = stamps.mapNotNull { s -> stampMatchRank(query, nameTexts(s), tagTexts(s))?.let { it to s } }
    return ranked.filter { it.first == 0 }.map { it.second } + ranked.filter { it.first == 1 }.map { it.second }
}

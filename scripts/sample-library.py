#!/usr/bin/env python3
"""The notes and books of Folio's screenshots, made from nothing: no picture of the docs shows anybody's own notes.

    uv run --with fonttools --with pillow --with pymupdf scripts/sample-library.py <folder>

writes knotes.db, knotes-reader.db and files/media/reader/ as the app (Folio Dev) keeps them. The writing is Kalam (OFL,
in the app's assets) as ink, one filled shape a letter, as "Keep letters as ink" makes it. The books are the public domain
openings of Walden, On the Origin of Species and Alice's Adventures in Wonderland.
"""
import hashlib, json, math, pathlib, random, shutil, sqlite3, subprocess, sys, tempfile, time, uuid
from fontTools.pens.recordingPen import DecomposingRecordingPen
from fontTools.ttLib import TTFont

ROOT = pathlib.Path(__file__).resolve().parent.parent
APP = "/data/user/0/com.allient.folio.dev/files/media/reader/"
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
W, H = 600.0, 960.0
INK, BLUE, RED, GREEN, YELLOW = "#1E2B28", "#2B4C9B", "#C0392B", "#2F7A68", "#55EAC243"
random.seed(7)
new = lambda: str(uuid.UUID(int=random.getrandbits(128), version=4))

def argb(colour):
    value = int(colour[1:], 16) | (0xFF000000 if len(colour) == 7 else 0)
    return value - (1 << 32) if value >= 1 << 31 else value

class Face:
    def __init__(self, name):
        font = TTFont(ROOT / f"apps/mobile/androidApp/src/main/assets/fonts/hand/{name}.ttf")
        self.glyphs, self.cmap, self.em = font.getGlyphSet(), font.getBestCmap(), font["head"].unitsPerEm

    def contours(self, name):
        pen = DecomposingRecordingPen(self.glyphs); self.glyphs[name].draw(pen); out, at = [], (0, 0)
        for op, args in pen.value:
            if op == "moveTo": out.append([args[0]]); at = args[0]
            elif op == "lineTo": out[-1].append(args[0]); at = args[0]
            elif op == "qCurveTo":
                points = list(args)
                for i, control in enumerate(points[:-1]):
                    end = points[-1] if i == len(points) - 2 else tuple((a + b) / 2 for a, b in zip(control, points[i + 1]))
                    out[-1] += [tuple((1 - t) ** 2 * a + 2 * t * (1 - t) * c + t * t * e for a, c, e in zip(at, control, end)) for t in (.25, .5, .75, 1)]
                    at = end
            elif op == "curveTo":
                a, b, end = args
                out[-1] += [tuple((1 - t) ** 3 * p + 3 * t * (1 - t) ** 2 * q + 3 * t * t * (1 - t) * r + t ** 3 * s for p, q, r, s in zip(at, a, b, end)) for t in (.2, .4, .6, .8, 1)]
                at = end
        return [c + [c[0]] for c in out if len(c) > 2]

HAND, NOTE = Face("Kalam"), Face("Caveat")

class Page:
    def __init__(self, template="ruled", paper="", height=H):
        self.id, self.template, self.paper, self.h, self.strokes, self.blocks = new(), template, paper, height, [], []

    def add(self, points, brush, colour, width, engine="jetpack-ink-v5", filled=False, variant=""):
        self.strokes.append(dict(id=new(), layerId="ink", tags=[], texture=.65, grain=1, angle=0, variant=variant, engine=engine, filled=filled,
            fillColor=argb(colour) if filled else None, lineStyle="solid", brush=brush, color=argb(colour), width=width,
            points=[dict(x=round(x / W, 5), y=round(y / self.h, 5), pressure=round(p, 3), elapsedMillis=i * 8) for i, (x, y, p) in enumerate(points)]))
        return self

    def write(self, text, x, y, size=17, colour=INK, face=HAND):
        """One line of writing from x, standing on y. Gives back where it ends."""
        scale, drop = size / face.em, 0
        for letter in text:
            name = face.cmap.get(ord(letter)); drop = drop * .7 + random.uniform(-.35, .35)
            shape = face.contours(name)
            if shape:
                area = lambda c: sum(a[0] * b[1] - b[0] * a[1] for a, b in zip(c, c[1:]))
                big = max(shape, key=lambda c: abs(area(c))); shape.remove(big); shape.insert(0, big)
                ring = []
                for contour in shape:
                    ring += contour if contour is big else [*contour, big[0]]
                self.add([(x + px * scale, y + drop - py * scale, 1) for px, py in ring], "Pen", colour, 2, "fill-cut-v1", True)
            x += face.glyphs[name].width * scale
        return x

    def draw(self, points, colour=INK, width=2.4, close=False, brush="Pen"):
        """A line by hand through the points: straight runs that are not quite straight."""
        if close: points = [*points, points[0]]
        out = []
        for (ax, ay), (bx, by) in zip(points, points[1:]):
            steps = max(3, int(math.hypot(bx - ax, by - ay) / 5)); bend = random.uniform(-1.1, 1.1)
            for i in range(steps + 1):
                t = i / steps; s = math.sin(t * math.pi) * bend
                out.append((ax + (bx - ax) * t + s, ay + (by - ay) * t + s, .55 + .2 * math.sin(t * math.pi)))
        return self.add(out, brush, colour, width)

    def curve(self, f, a, b, colour=INK, width=2.4, steps=60, brush="Pen"):
        return self.add([(*f(a + (b - a) * i / steps), .6 + .15 * math.sin(i / steps * math.pi)) for i in range(steps + 1)], brush, colour, width)

    def round(self, x, y, rx, ry, colour=INK, width=2.4):
        return self.curve(lambda t: (x + rx * math.cos(t) * (1 + .012 * math.sin(3 * t)), y + ry * math.sin(t)), -2, 4.4, colour, width)

    def box(self, x, y, w, h, colour=BLUE): return self.draw([(x, y), (x + w, y + 1), (x + w - 1, y + h), (x + 1, y + h - 1)], colour, close=True)

    def arrow(self, ax, ay, bx, by, colour=BLUE):
        self.draw([(ax, ay), (bx, by)], colour); turn = math.atan2(by - ay, bx - ax)
        return self.draw([(bx - 11 * math.cos(turn + s * .5), by - 11 * math.sin(turn + s * .5)) if s else (bx, by) for s in (1, 0, -1)], colour)

    def under(self, before, words, x, y, size=17):
        """The highlighter over [words], which stand after [before] on the line that starts at x."""
        wide = lambda text: sum(HAND.glyphs[HAND.cmap[ord(c)]].width for c in text) * size / HAND.em
        return self.mark(x + wide(before) + 3, y - size * .32, wide(words) - 6)

    def mark(self, x, y, w, colour=YELLOW): return self.add([(x + w * i / 12, y, 1) for i in range(13)], "Highlighter", colour, 20, variant="round")

    def sticky(self, x, y, w, h, text, fill, size=13):
        self.blocks.append(dict(id=new(), kind="sticky", x=x / W, y=y / self.h, width=w / W, height=h / self.h, layerId="ink", fill=argb(fill), text=text, textSize=size,
            rows=[], columns=[], headerRow=False, headerColumn=False, borderWidth=3, borderColor=argb(INK), headerFill=argb("#E7EEEA"), z=1, merges=[]))
        return self

    def payload(self):
        out = dict(id=self.id, template=self.template, outline="", layers=[dict(id="ink", name="Layer 1", visible=True, locked=False)], strokes=self.strokes, texts=[], images=[], blocks=self.blocks)
        return out | (dict(paperColor=self.paper) if self.paper else {})

def lines(page, x, y, text, size=17, gap=30, colour=INK):
    for i, line in enumerate(text.strip().split("\n")): page.write(line.strip(), x, y + i * gap, size, colour)
    return page

def biology():
    p = Page("dots"); p.write("Photosynthesis", 48, 74, 34); p.draw([(50, 86), (270, 83)], RED, 4); p.write("Lecture 6", 478, 70, 17, BLUE)
    p.under("Plants turn ", "light energy", 48, 134); p.under("The ", "Calvin cycle", 48, 224)
    lines(p, 48, 134, "Plants turn light energy into chemical energy.\nIt happens in the chloroplast, in two stages.\nThe light reactions make ATP and NADPH.\nThe Calvin cycle uses them to build sugar.")
    for i, (x, name, under) in enumerate([(48, "Light", "sun"), (236, "Thylakoid", "ATP, NADPH"), (424, "Stroma", "sugar")]):
        p.box(x, 276, 128, 66); p.write(name, x + 18, 306, 20, BLUE); p.write(under, x + 18, 330, 14, BLUE)
        if i: p.arrow(x - 56, 309, x - 6, 309)
    p.write("6 CO", 92, 402, 23); p.write("2", 142, 408, 14); p.write("+ 6 H", 156, 402, 23); p.write("2", 214, 408, 14); p.write("O", 224, 402, 23); p.arrow(252, 394, 306, 394, INK)
    p.write("C", 320, 402, 23); p.write("6", 336, 408, 14); p.write("H", 346, 402, 23); p.write("12", 363, 408, 14); p.write("O", 380, 402, 23); p.write("6", 398, 408, 14); p.write("+ 6 O", 412, 402, 23); p.write("2", 470, 408, 14)
    # A leaf cut through, with its labels.
    p.curve(lambda t: (70 + 210 * t, 560 - 86 * math.sin(math.pi * t) ** .8), 0, 1, GREEN, 3.4); p.curve(lambda t: (70 + 210 * t, 560 + 80 * math.sin(math.pi * t) ** .8), 0, 1, GREEN, 3.4)
    p.draw([(48, 562), (280, 560)], GREEN, 3)
    for x in (112, 148, 184, 220):
        p.draw([(x, 560), (x + 26, 508 + abs(x - 160) * .22)], GREEN, 2); p.draw([(x, 562), (x + 26, 610 - abs(x - 160) * .22)], GREEN, 2)
    p.write("The leaf", 130, 676, 17, GREEN)
    p.draw([(336, 636), (336, 480)]); p.draw([(336, 636), (548, 637)]); p.curve(lambda t: (338 + 205 * t, 634 - 126 * (1 - math.exp(-4.5 * t))), 0, 1, RED, 3)
    p.write("rate", 342, 490, 15); p.write("light", 512, 658, 15); p.write("levels off here", 432, 496, 15, RED)
    p.write("For the exam", 48, 736, 22); p.draw([(48, 744), (170, 743)], INK, 2)
    for i, text in enumerate(["What limits the rate: light, CO2, warmth", "Where each stage takes place", "Draw the Calvin cycle from memory"]):
        y = 778 + i * 34; p.box(50, y - 13, 15, 15, INK); p.write(text, 80, y)
        if i < 2: p.draw([(52, y - 7), (58, y), (72, y - 20)], GREEN, 3)
    return p

def cell():
    p = Page("dots"); p.write("The cell", 48, 74, 34); p.round(300, 330, 215, 170, GREEN, 3.4); p.round(268, 330, 66, 60, BLUE, 3); p.round(276, 338, 20, 18, BLUE, 3)
    for x, y in ((420, 270), (410, 410), (170, 430)): p.round(x, y, 34, 17, RED, 2.6); p.draw([(x - 22, y + 3), (x - 8, y - 7), (x + 6, y + 6), (x + 20, y - 4)], RED, 2)
    p.write("nucleus", 40, 180, 17, BLUE); p.arrow(92, 190, 214, 296, BLUE); p.write("mitochondria", 460, 164, 17, RED); p.arrow(500, 176, 436, 250, RED)
    return lines(p, 48, 580, "The membrane decides what comes in.\nThe nucleus keeps the DNA.\nMitochondria release the energy of sugar.", gap=34)

def lamp():
    p = Page("dots"); p.write("Desk lamp", 48, 74, 34); p.write("version 3", 490, 70, 16, BLUE)
    p.draw([(210, 520), (390, 520), (402, 542), (198, 542)], close=True, width=3); p.draw([(298, 518), (232, 330), (372, 196)], width=3.4); p.draw([(306, 518), (242, 332), (380, 204)], width=3.4)
    p.round(237, 331, 11, 11, width=3); p.draw([(360, 180), (396, 218), (470, 250), (412, 140)], close=True, width=3)
    for x, y in ((424, 300), (456, 304), (488, 296)): p.draw([(x - 6, y - 36), (x + 4, y)], "#D9A514", 3)
    p.write("turns all the way", 60, 320, 16, BLUE); p.arrow(168, 326, 218, 330); p.write("warm light, 2700 K", 426, 130, 16, BLUE); p.write("steel, 1.2 kg", 432, 536, 16, BLUE)
    p.arrow(196, 574, 404, 574); p.arrow(404, 574, 196, 574); p.write("180 mm", 270, 600, 17, BLUE)
    p.sticky(48, 660, 190, 130, "Ask the workshop about the hinge", "#FBE7A1", 15); p.under("", "Cable inside", 300, 700)
    return lines(p, 300, 700, "Cable inside the arm\nDimmer in the base\nPrototype by Friday", gap=38)

def travel():
    p = Page("blank"); p.write("Lake days", 48, 84, 38); p.write("Saturday", 486, 80, 18, BLUE)
    p.draw([(40, 420), (150, 270), (200, 330), (310, 180), (430, 340), (480, 290), (566, 420)], width=3); p.draw([(272, 232), (292, 250), (312, 228), (334, 252), (352, 236)], BLUE, 2.4)
    p.round(476, 176, 32, 32, "#D9A514", 3)
    for k in range(4): p.curve(lambda t, k=k: (60 + k * 24 + (470 - k * 50) * t, 450 + k * 22 + 4 * math.sin(t * 22)), 0, 1, BLUE, 2.4)
    p.draw([(330, 470), (420, 468), (404, 488), (346, 488)], RED, 3, close=True); p.draw([(376, 468), (376, 400), (414, 458), (376, 460)], RED, 2.6)
    return lines(p, 48, 590, "We took the early train and walked round the\nwater before lunch. Nobody else on the path.\nThe boats go out at ten and at three.\nBring the small paint box next time.", gap=34)

def ideas():
    p = Page("ruled"); p.write("Ideas", 48, 74, 34); p.draw([(50, 85), (134, 83)], GREEN, 4)
    return lines(p, 48, 144, "A shelf that is also a desk\nA map of every bench in town\nPhoto walk: only things that are blue\nLearn ten bird songs\nCook one new soup a month\nLetters instead of messages in June", 19, 40)

def calculus():
    p = Page("grid"); p.write("Integrals", 48, 74, 34); p.draw([(90, 420), (90, 170)]); p.draw([(70, 400), (530, 400)]); f = lambda x: 360 - 150 * math.sin((x - 90) / 170) ** 2 - (x - 90) * .1
    p.curve(lambda x: (x, f(x)), 92, 510, RED, 3.2)
    for i in range(12): x = 170 + i * 20; p.draw([(x, 398), (x, f(x) + 3)], BLUE, 1.8)
    p.write("a", 164, 424, 19, BLUE); p.write("b", 388, 424, 19, BLUE); p.write("y = f(x)", 440, 180, 19, RED); p.under("The area is ", "F(b) - F(a)", 48, 500, 19)
    return lines(p, 48, 500, "The area is F(b) - F(a), where F' = f\nFirst find F, then put in the limits.\nCheck: take the derivative of F.", 19, 42)

def spanish():
    p = Page("ruled"); p.write("Ser y estar", 48, 74, 34); lines(p, 48, 140, "Soy de Lima.\nEstoy en casa.\nEs tarde.\nEl agua est\u00e1 fr\u00eda.\nSomos amigos.", 20, 42)
    p.under("", "Soy", 48, 140, 20); p.under("", "Estoy", 48, 182, 20); return lines(p, 330, 140, "I am from Lima.\nI am at home.\nIt is late.\nThe water is cold.\nWe are friends.", 18, 42, BLUE)

def board():
    p = Page("inf-dots"); spots = [(150, 190, "Sketchbook"), (450, 170, "Museum"), (130, 560, "Music"), (460, 580, "Garden"), (300, 740, "Long walks")]
    for x, y, name in spots:
        dx, dy = x - 300, y - 380; n = math.hypot(dx, dy); p.draw([(300 + dx / n * 84, 380 + dy / n * 50), (x - dx / n * 66, y - dy / n * 36)], INK, 2.6); p.round(x, y, 74, 38, BLUE, 3); p.write(name, x - 48, y + 7, 19, BLUE)
    p.round(300, 380, 96, 52, GREEN, 4); p.write("Slow summer", 232, 388, 22, GREEN); p.sticky(436, 330, 110, 90, "One thing a week is enough", "#CFE3F7", 13)
    return p

WALDEN = ("Walden", "Henry David Thoreau", "#24493F", [("Economy", """When I wrote the following pages, or rather the bulk of them, I lived alone, in the woods, a mile from any neighbor, in a house which I had built myself, on the shore of Walden Pond, in Concord, Massachusetts, and earned my living by the labor of my hands only. I lived there two years and two months. At present I am a sojourner in civilized life again.
I should not obtrude my affairs so much on the notice of my readers if very particular inquiries had not been made by my townsmen concerning my mode of life, which some would call impertinent, though they do not appear to me at all impertinent, but, considering the circumstances, very natural and pertinent."""),
 ("Where I Lived, and What I Lived For", """I went to the woods because I wished to live deliberately, to front only the essential facts of life, and see if I could not learn what it had to teach, and not, when I came to die, discover that I had not lived. I did not wish to live what was not life, living is so dear; nor did I wish to practise resignation, unless it was quite necessary.
Our life is frittered away by detail. Simplicity, simplicity, simplicity! I say, let your affairs be as two or three, and not a hundred or a thousand; instead of a million count half a dozen, and keep your accounts on your thumb-nail."""),
 ("Conclusion", """I learned this, at least, by my experiment: that if one advances confidently in the direction of his dreams, and endeavors to live the life which he has imagined, he will meet with a success unexpected in common hours.""")])
ORIGIN = ("On the Origin of Species", "Charles Darwin", "#6A3B2A", [("Introduction", """When on board H.M.S. Beagle, as naturalist, I was much struck with certain facts in the distribution of the inhabitants of South America, and in the geological relations of the present to the past inhabitants of that continent. These facts seemed to me to throw some light on the origin of species, that mystery of mysteries, as it has been called by one of our greatest philosophers.""")])
ALICE = ("Alice in Wonderland", "Lewis Carroll", "#3B4F86", [("Down the Rabbit-Hole", """Alice was beginning to get very tired of sitting by her sister on the bank, and of having nothing to do: once or twice she had peeped into the book her sister was reading, but it had no pictures or conversations in it, and what is the use of a book, thought Alice, without pictures or conversations?""")])

def book(out, title, author, colour, chapters):
    """A PDF printed by Chrome, with its contents, and the picture of its first page."""
    import pymupdf
    body = "".join(f"<section><h2>{name}</h2>" + "".join(f"<p>{x}</p>" for x in text.split("\n")) + "</section>" for name, text in chapters)
    html = f"""<meta charset=utf-8><title>{title}</title><style>@page{{size:148mm 232mm;margin:20mm 17mm}}@page:first{{margin:0}}body{{margin:0;font:13.5pt/1.62 Georgia,serif;color:#222}}
    header{{height:231mm;background:{colour};color:#fff;break-after:page;box-sizing:border-box;padding:64mm 18mm;-webkit-print-color-adjust:exact}}h1{{font-size:35pt;line-height:1.12;font-weight:500;margin:0 0 9mm}}header p{{font-size:15pt}}
    section{{break-after:page}}h2{{font-size:17pt;font-weight:500;margin:12mm 0 9mm}}p{{margin:0 0 4mm;text-align:justify;hyphens:auto}}</style><html lang=en><header><h1>{title}</h1><p>{author}</p></header>{body}"""
    with tempfile.TemporaryDirectory() as place:
        source, pdf = pathlib.Path(place, "b.html"), pathlib.Path(place, "b.pdf"); source.write_text(html)
        subprocess.run([CHROME, "--headless", "--no-pdf-header-footer", "--generate-pdf-document-outline", f"--user-data-dir={place}/p", f"--print-to-pdf={pdf}", source.as_uri()], check=True, capture_output=True, timeout=60)
        data = pdf.read_bytes()
    name = hashlib.sha256(data).hexdigest(); (out / f"{name}.pdf").write_bytes(data); paper = pymupdf.open(stream=data)
    paper[0].get_pixmap(dpi=80).save(out / f"{name}.jpg"); return name, len(paper)

def main(target):
    media = target / "files/media/reader"; media.mkdir(parents=True, exist_ok=True); now = int(time.time() * 1000); hour = 3_600_000
    folders = [dict(id=new(), name=n, color=c, style=s) for n, c, s in (("Biology", "sage", "classic"), ("Work", "blue", "classic"), ("Personal", "peach", "classic"))]
    notes = [("Lecture notes", [biology(), cell()], "", None, False, False), ("The cell", [cell()], "", 0, False, False), ("Desk lamp", [lamp()], "", 1, False, False), ("Slow summer", [board()], "", None, False, True), ("Lake days", [travel()], "art:mountains", 2, True, False),
        ("Calculus", [calculus()], "art:ruler-set", None, False, False), ("Spanish", [spanish()], "#3E7CC9", None, False, False), ("Ideas", [ideas()], "", None, False, False)]
    for name in ("knotes.db", "knotes-reader.db"): (target / name).unlink(missing_ok=True)
    db = sqlite3.connect(target / "knotes.db"); db.executescript("""CREATE TABLE android_metadata (locale TEXT); INSERT INTO android_metadata VALUES('en_US');
        CREATE TABLE notebooks(id TEXT PRIMARY KEY, title TEXT NOT NULL, updated_at INTEGER NOT NULL, payload TEXT NOT NULL);
        CREATE TABLE pages(id TEXT PRIMARY KEY, notebook_id TEXT NOT NULL, position INTEGER NOT NULL, payload TEXT NOT NULL);
        CREATE INDEX pages_notebook_position ON pages(notebook_id, position); CREATE TABLE settings(key TEXT PRIMARY KEY, value TEXT NOT NULL);""")
    text = lambda value: json.dumps(value, separators=(",", ":"), ensure_ascii=False)
    for i, (title, pages, cover, folder, favourite, infinite) in enumerate(notes):
        at = now - i * 9 * hour; note = new()
        fields = dict(id=note, title=title, updatedAt=at, lastViewedPageId=pages[0].id, infiniteCanvas=infinite, canvasVersion=1, createdAt=at - 90 * hour, deletedAt=0) | (dict(cover=cover) if cover else {})
        fields |= dict(pins=[], folderId="" if folder is None else folders[folder]["id"], favorite=favourite, openedAt=at, tags=["exam"] if i == 0 else [], attachments=[])
        db.execute("INSERT INTO notebooks VALUES(?,?,?,?)", (note, title, at, text(fields)))
        for n, page in enumerate(pages): db.execute("INSERT INTO pages VALUES(?,?,?,?)", (page.id, note, n, text(page.payload())))
    db.executemany("INSERT INTO settings VALUES(?,?)", [("legacy_migrated", "1"), ("library", text(dict(folders=folders, downloads=[])))]); db.execute("PRAGMA user_version = 1"); db.commit(); db.close()
    db = sqlite3.connect(target / "knotes-reader.db"); db.executescript("""CREATE TABLE android_metadata (locale TEXT); INSERT INTO android_metadata VALUES('en_US');
        CREATE TABLE documents (id TEXT PRIMARY KEY, hash TEXT NOT NULL UNIQUE, payload TEXT NOT NULL, opened_at INTEGER NOT NULL);
        CREATE TABLE annotations (id TEXT PRIMARY KEY, document_id TEXT NOT NULL REFERENCES documents(id) ON DELETE CASCADE, payload TEXT NOT NULL, created_at INTEGER NOT NULL);
        CREATE INDEX annotations_document ON annotations(document_id, created_at);""")
    for i, item in enumerate((WALDEN, ORIGIN, ALICE)):
        name, pages = book(media, *item); at = now - (i * 14 + 4) * hour; doc = new()
        db.execute("INSERT INTO documents VALUES(?,?,?,?)", (doc, name, text(dict(id=doc, title=item[0], author=item[1], format="pdf", path=f"{APP}{name}.pdf", cover=dict(path=f"{APP}{name}.jpg"), hash=name, pageCount=pages,
            locator='{"page":%d}' % (2 if i == 0 else 0), progress=.5 if i == 0 else 0, openedAt=at, sourceUri="", favorite=i == 0, createdAt=at, deletedAt=0)), at))
    db.execute("PRAGMA user_version = 1"); db.commit(); db.close()

if __name__ == "__main__": main(pathlib.Path(sys.argv[1]))

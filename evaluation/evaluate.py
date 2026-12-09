#!/usr/bin/env python3
"""Generate original study pages and score installed Tesseract plus the app's Java layout."""
import argparse
import base64
import itertools
import json
import os
import re
import statistics
import subprocess
import tempfile
import time
import unicodedata
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parents[1]
MODELS = ROOT / "app/src/main/assets/tessdata"
JAVA = ROOT / "app/src/main/java/org/echovision/capture"
SIZE = (1450, 1900)


def font(family, size):
    path = subprocess.check_output(["fc-match", "-f", "%{file}", family], text=True)
    return ImageFont.truetype(path, size)


def page(subject, lines, language, style, kind, target):
    image = Image.new("RGB", SIZE, "#ffffff")
    draw = ImageDraw.Draw(image)
    if language == "ar":
        family = "Noto Nastaliq Urdu" if style == "handwriting-style" else "Noto Naskh Arabic"
        anchor, x, direction = "ra", 1335, "rtl"
    else:
        family = "DejaVu Sans:style=Oblique" if style == "handwriting-style" else "DejaVu Sans"
        anchor, x, direction = "la", 115, "ltr"
    title_family = "DejaVu Sans" if language == "ar" and re.search("[a-zA-Z]", subject) else family
    draw.text((x, 100), subject, fill="#171717", font=font(title_family, 67), anchor=anchor,
              direction=direction)
    for i, text in enumerate(lines):
        line_family = family
        if language == "ar" and re.search("[a-zA-Z]", text):
            line_family = "DejaVu Sans" if style != "handwriting-style" else "DejaVu Sans:style=Oblique"
        y = 270 + i * 122 + (i % 3) * 9 * (style == "handwriting-style")
        draw.text((x, y), text, fill="#252525", font=font(line_family, 49), anchor=anchor,
                  direction=direction)
    if kind == "graph":
        left, top = 180, 1020
        draw.line((left, top, left, 1600, 1230, 1600), fill="black", width=6)
        points = [(left + 130, 1490), (left + 440, 1310), (left + 720, 1120)]
        draw.line(points, fill="#065588", width=12)
        for px, py in points:
            draw.ellipse((px - 10, py - 10, px + 10, py + 10), fill="#065588")
        draw.text((100, 962), "Distance (m)", fill="black", font=font("DejaVu Sans", 39))
        draw.text((970, 1630), "Time (s)", fill="black", font=font("DejaVu Sans", 39))
    if kind == "diagram":
        for x0 in (230, 800):
            draw.rounded_rectangle((x0, 1010, x0 + 410, 1170), radius=28, width=5,
                                   outline="#382069")
        draw.line((643, 1090, 798, 1090), fill="black", width=9)
        draw.polygon(((798, 1090), (765, 1070), (765, 1110)), fill="black")
        draw.text((255, 1060), "Root", fill="black", font=font("DejaVu Sans", 54))
        draw.text((830, 1060), "Stem", fill="black", font=font("DejaVu Sans", 54))
    if kind == "table":
        for y in (980, 1100, 1220, 1340):
            draw.line((130, y, 1320, y), fill="black", width=5)
        for col in (130, 690, 1320):
            draw.line((col, 980, col, 1340), fill="black", width=5)
        for y, row in enumerate((("Time (s)", "Distance (m)"), ("2", "4"), ("3", "6"))):
            for x0, value in zip((155, 720), row):
                draw.text((x0, 1010 + 120 * y), value, fill="black", font=font("DejaVu Sans", 43))
    if style == "scanned":
        image = image.resize((1088, 1425)).rotate(1.4, fillcolor="#eeeeee",
                                                resample=Image.Resampling.BICUBIC)
        image = image.filter(ImageFilter.GaussianBlur(radius=.72))
    target.parent.mkdir(parents=True, exist_ok=True)
    image.save(target, quality=81 if style == "scanned" else 94)
    visual_text = {"graph": ["Distance (m)", "Time (s)"], "diagram": ["Root", "Stem"],
                   "table": ["Time (s)", "Distance (m)", "2", "4", "3", "6"]}
    return [subject, *lines, *visual_text.get(kind, [])], image.size


def columns(target, language):
    ar = language == "ar"
    face = font("Noto Naskh Arabic" if ar else "DejaVu Sans", 46)
    heading = "مراجعة العلوم" if ar else "Science review"
    image = Image.new("RGB", SIZE, "white")
    draw = ImageDraw.Draw(image)
    draw.text((725, 90), heading, fill="black", font=font(
        "Noto Naskh Arabic" if ar else "DejaVu Sans", 68), anchor="ma",
        direction="rtl" if ar else "ltr")
    left, right = (
        (["القوة والحركة", "تتغير سرعة الجسم", "نقيس المسافة بالمتر", "تؤثر القوة في الحركة"],
         ["الحرارة والطاقة", "تنتقل الحرارة بالتوصيل", "الجسيمات تتحرك دائما", "نقيس درجة الحرارة"])
        if ar else
        (["Forces and motion", "A force changes motion", "Speed compares distance", "Friction opposes motion"],
         ["Heat and energy", "Warm particles move", "Metals conduct heat", "Water absorbs energy"]))
    for items, x in ((left, 115 if not ar else 645), (right, 810 if not ar else 1350)):
        for i, line in enumerate(items):
            draw.text((x, 285 + i * 160), line, fill="black", font=face,
                      anchor="ra" if ar else "la", direction="rtl" if ar else "ltr")
    image.save(target, quality=93)
    return [heading, *(right + left if ar else left + right)], image.size


PAGES = {
    "en-printed": ("Motion and distance", ["Distance changes as time passes.",
                  "A straight line shows steady speed.", "v = d / t"], "en", "printed", "graph"),
    "en-scanned": ("Waves and measurement", ["The wave travels along the spring.",
                  "Measure the spacing between peaks.", "Speed = frequency × wavelength"], "en", "scanned", "table"),
    "en-handwriting-style": ("Plant transport", ["Roots take up water from soil.",
                           "Water travels through the stem.", "Leaves lose water to the air."],
                           "en", "handwriting-style", "diagram"),
    "ar-printed": ("انتقال الحرارة", ["تنتقل الحرارة من الجسم الساخن إلى الجسم البارد.",
                   "المعادن موصلات جيدة للحرارة.", "الخشب عازل ضعيف التوصيل."], "ar", "printed", ""),
    "ar-scanned": ("التفاعلات الكيميائية", ["تُحفظ الذرات أثناء التفاعل.",
                   "ينتج الماء من اتحاد الهيدروجين والأكسجين.", "2H₂ + O₂ → 2H₂O"], "ar", "scanned", ""),
    "ar-handwriting-style": ("دورة الماء", ["يتبخر الماء عند ارتفاع الحرارة.",
                  "يتكاثف البخار ويتحول إلى قطرات.", "تعود القطرات إلى الأرض على شكل مطر."],
                  "ar", "handwriting-style", ""),
    "mixed-printed": ("مراجعة الفيزياء", ["السرعة Speed تقاس بالمتر لكل ثانية.",
                     "المصطلح Acceleration يعني التسارع.", "v = d / t"], "ar", "printed", ""),
    "mixed-scanned": ("الطاقة والحركة", ["الطاقة Energy يمكن أن تنتقل بين الأجسام.",
                     "نسجل الزمن Time في جدول القياس.", "F = m × a"], "ar", "scanned", ""),
    "mixed-handwriting-style": ("ملاحظات Biology", ["الجذر Root يمتص الماء.",
                     "الساق Stem ينقل الماء للأوراق.", "نراجع الرسم Diagram بعد قراءة النص."],
                     "ar", "handwriting-style", ""),
}


def normal(text):
    value = unicodedata.normalize("NFC", text)
    # Ignore embedding controls and layout whitespace while preserving letters, accents and digits.
    value = "".join(c for c in value if unicodedata.category(c) != "Cf")
    return " ".join(value.split())


def edit(source, hypothesis):
    previous = list(range(len(hypothesis) + 1))
    for i, left in enumerate(source, 1):
        current = [i]
        for j, right in enumerate(hypothesis, 1):
            current.append(min(current[-1] + 1, previous[j] + 1, previous[j - 1] + (left != right)))
        previous = current
    return previous[-1]


def score(source, output):
    reference, prediction = normal(source), normal(output)
    ref_words, pred_words = reference.split(), prediction.split()
    return {"cer": edit(reference, prediction) / len(reference),
            "wer": edit(ref_words, pred_words) / len(ref_words)}


def order_scores(expected, output):
    sequences = []
    haystack = normal(output)
    for i, text in enumerate(expected):
        position = haystack.find(normal(text))
        if position >= 0:
            sequences.append((i, position))
    pairs = list(itertools.combinations(sequences, 2))
    return {"covered": len(sequences), "anchors": len(expected),
            "correct_pairs": sum(left[1] < right[1] for left, right in pairs),
            "compared_pairs": len(pairs)}


def ocr(path, mode, language, output="txt"):
    env = {**os.environ, "OMP_THREAD_LIMIT": "1"}
    start = time.perf_counter()
    command = ["tesseract", str(path), "stdout", "--tessdata-dir", str(MODELS),
               "-l", language, "--psm", str(mode)]
    if output != "txt":
        command.extend(["-c", "tessedit_create_tsv=1"])
    response = subprocess.run(command, env=env, check=True, text=True,
                              stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    return response.stdout, time.perf_counter() - start


def analyze(target, classes, size, language):
    tsv, seconds = ocr(target, 3, language, "tsv")
    fallback_tsv, fallback_time = ocr(target, 6, language, "tsv")
    start = time.perf_counter()
    result = subprocess.run(["java", "-cp", str(classes), "org.echovision.capture.LayoutProbe",
                             *map(str, size), str(target)], input=tsv + "\n---ECHO-SINGLE-BLOCK---\n" + fallback_tsv, text=True, check=True,
                            stdout=subprocess.PIPE)
    blocks = []
    rows = result.stdout.splitlines()
    chart = rows[1].split("\t")[1]
    if rows[0] == "SECOND_PASS":
        seconds += fallback_time
    for line in rows[2:]:
        kind, supported, literal = line.split("\t", 2)
        blocks.append({"kind": kind, "readable": supported == "true",
                       "literal": base64.b64decode(literal).decode()})
    return blocks, chart, seconds + time.perf_counter() - start


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    cases = {}
    for name, spec in PAGES.items():
        cases[name] = page(*spec, args.out / f"{name}.jpg")
    for language in ("en", "ar"):
        cases[language + "-columns"] = columns(args.out / (language + "-columns.jpg"), language)
    with tempfile.TemporaryDirectory() as target:
        classes = Path(target)
        subprocess.run(["javac", "-encoding", "UTF-8", "-d", target, str(JAVA / "DocumentPage.java"), str(JAVA / "Notation.java"),
                        str(JAVA / "ChartGeometry.java"), str(ROOT / "evaluation/LayoutProbe.java")], check=True)
        results = {}
        for label, (expected, size) in cases.items():
            language = "eng+ara" if label.startswith("en-") else "ara+eng"
            baseline, baseline_time = ocr(args.out / f"{label}.jpg", 6, language)
            blocks, chart, structured_time = analyze(args.out / f"{label}.jpg", classes, size, language)
            structured = "\n".join(block["literal"] for block in blocks)
            supported = "\n".join(block["literal"] for block in blocks if block["readable"])
            source = "\n".join(expected)
            results[label] = {
                "baseline": {**score(source, baseline), "seconds": baseline_time},
                "structured": {**score(source, structured), "seconds": structured_time},
                "supported": score(source, supported),
                "baseline_order": order_scores(expected, baseline),
                "structured_order": order_scores(expected, structured),
                "chart_trend": chart,
                "chart_truth": "RISING" if label == "en-printed" else "NONE",
                "reference": expected,
                "ocr_baseline": baseline,
                "blocks": blocks,
            }
    for variant in ("baseline", "structured", "supported"):
        for key in ("cer", "wer"):
            print(f"{variant} {key}: {statistics.mean(r[variant][key] for r in results.values()):.3f}")
        if variant != "supported":
            print(f"{variant} median seconds: {statistics.median(r[variant]['seconds'] for r in results.values()):.3f}")
    (args.out / "results.json").write_text(json.dumps(results, ensure_ascii=False, indent=2) + "\n")


if __name__ == "__main__":
    main()

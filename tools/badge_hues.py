#!/usr/bin/env python3
"""Month-badge hues for the trip date line.

Seven OKLCH hues, equal steps from 25° (red, this month) to 305° (violet, six
months out). Each hue becomes a (soft fill, solid text) pair in light and dark,
checked against the Ethan category-tint rules. Prints Kotlin Color literals.

    python3 tools/badge_hues.py
"""
import math
import sys

# CSS Color 4, OKLab <-> XYZ D65 and XYZ <-> linear sRGB (64-bit matrices).
XYZ_TO_LMS = (
    (0.8190224379967030, 0.3619062600528904, -0.1288737815209879),
    (0.0329836539323885, 0.9292868615863434, 0.0361446663506424),
    (0.0481771893596242, 0.2642395317527308, 0.6335478284694309),
)
LMS_TO_OKLAB = (
    (0.2104542683093140, 0.7936177747023054, -0.0040720430116193),
    (1.9779985324311684, -2.4285922420485799, 0.4505937096174110),
    (0.0259040424655478, 0.7827717124575296, -0.8086757549230774),
)
OKLAB_TO_LMS = (
    (1.0, 0.3963377773761749, 0.2158037573099136),
    (1.0, -0.1055613458156586, -0.0638541728258133),
    (1.0, -0.0894841775298119, -1.2914855480194092),
)
LMS_TO_XYZ = (
    (1.2268798758459243, -0.5578149944602171, 0.2813910456659647),
    (-0.0405757452148008, 1.1122868032803170, -0.0717110580655164),
    (-0.0763729366746601, -0.4214933324022432, 1.5869240198367816),
)
LIN_TO_XYZ = (
    (506752 / 1228815, 87881 / 245763, 12673 / 70218),
    (87098 / 409605, 175762 / 245763, 12673 / 175545),
    (7918 / 409605, 87881 / 737289, 1001167 / 1053270),
)
XYZ_TO_LIN = (
    (12831 / 3959, -329 / 214, -1974 / 3959),
    (-851781 / 878810, 1648619 / 878810, 36519 / 878810),
    (705 / 12673, -2585 / 12673, 705 / 667),
)

# Light chroma is the most every hue can share. Red and blue leave sRGB before
# a more saturated fill is dark enough to read against the near-white card.
LIGHT_CARD = (0xFD, 0xFC, 0xF9)
DARK_CARD = (0x2B, 0x27, 0x1F)
LIGHT_SOFT_C = 0.06
LIGHT_SOLID_C = 0.08
DARK_SOFT_C = 0.05
DARK_SOLID_C = 0.12
HUE_COUNT = 7


def multiply(matrix, vector):
    return tuple(sum(a * b for a, b in zip(row, vector)) for row in matrix)


def cube_root(value):
    return math.copysign(abs(value) ** (1 / 3), value)


def linearize(channel):
    sign = -1 if channel < 0 else 1
    magnitude = abs(channel)
    if magnitude <= 0.04045:
        return channel / 12.92
    return sign * ((magnitude + 0.055) / 1.055) ** 2.4


def encode(channel):
    sign = -1 if channel < 0 else 1
    magnitude = abs(channel)
    if magnitude > 0.0031308:
        return sign * (1.055 * (magnitude ** (1 / 2.4)) - 0.055)
    return 12.92 * channel


def oklch_to_oklab(lightness, chroma, hue):
    radians = math.radians(hue)
    return (lightness, chroma * math.cos(radians), chroma * math.sin(radians))


def oklab_to_oklch(lightness, a, b):
    chroma = math.hypot(a, b)
    hue = math.degrees(math.atan2(b, a)) % 360
    return lightness, chroma, hue


def oklab_to_linear(lab):
    lms = multiply(OKLAB_TO_LMS, lab)
    xyz = multiply(LMS_TO_XYZ, tuple(channel ** 3 for channel in lms))
    return multiply(XYZ_TO_LIN, xyz)


def linear_to_oklab(rgb):
    xyz = multiply(LIN_TO_XYZ, rgb)
    lms = multiply(XYZ_TO_LMS, xyz)
    return multiply(LMS_TO_OKLAB, tuple(cube_root(channel) for channel in lms))


def in_gamut(linear):
    return all(-1e-4 <= channel <= 1 + 1e-4 for channel in linear)


def to_bytes(lightness, chroma, hue):
    linear = oklab_to_linear(oklch_to_oklab(lightness, chroma, hue))
    if not in_gamut(linear):
        return None
    encoded = tuple(encode(min(1.0, max(0.0, channel))) for channel in linear)
    return tuple(min(255, max(0, int(math.floor(channel * 255 + 0.5)))) for channel in encoded)


def oklch_of(rgb):
    linear = tuple(linearize(channel / 255) for channel in rgb)
    return oklab_to_oklch(*linear_to_oklab(linear))


def luminance(rgb):
    red, green, blue = (linearize(channel / 255) for channel in rgb)
    return 0.2126 * red + 0.7152 * green + 0.0722 * blue


def contrast(first, second):
    lighter = max(luminance(first), luminance(second))
    darker = min(luminance(first), luminance(second))
    return (lighter + 0.05) / (darker + 0.05)


def hue_delta(first, second):
    gap = (first - second) % 360
    return gap if gap <= 180 else 360 - gap


def hues():
    # (305 - 25) / 6, shown to one decimal: 25, 71.7, 118.3, 165, 211.7, 258.3, 305.
    return [25 + index * (305 - 25) / 6 for index in range(HUE_COUNT)]


def hue_label(hue):
    return f"{hue:.1f}".rstrip("0").rstrip(".")


def steps(start, stop, step):
    count = int(round((stop - start) / step))
    return [start + index * step for index in range(count + 1)]


def fit(card, hue, chroma, lightness_band, *, soft, target_lightness):
    """Lightness and a small hue nudge so the 8-bit color still sits on this hue."""
    best = None
    for lightness in steps(lightness_band[0], lightness_band[1], 0.001):
        for nudge in steps(-6, 6, 0.25):
            rgb = to_bytes(lightness, chroma, hue + nudge)
            if rgb is None:
                continue
            measured_l, measured_c, measured_h = oklch_of(rgb)
            if measured_l <= 0:
                continue
            ratio = contrast(rgb, card)
            relative = measured_c / measured_l
            drift = hue_delta(measured_h, hue)
            if drift > 2:
                continue
            if soft:
                if not 1.13 <= ratio <= 1.5 or relative > 0.2:
                    continue
                if card is DARK_CARD and not (0.1 <= relative <= 0.2 and 0.30 <= measured_l <= 0.40):
                    continue
                score = (abs(ratio - 1.3), drift, abs(measured_l - target_lightness), abs(nudge))
            else:
                if ratio < 4.5:
                    continue
                text_is_dark = luminance(rgb) < luminance(card)
                on_light_card = card[0] > 128
                if text_is_dark != on_light_card:
                    continue
                shortfall = 0 if ratio >= 4.7 else 4.7 - ratio
                score = (shortfall, abs(lightness - target_lightness), drift, abs(nudge))
            if best is None or score < best[0]:
                best = (score, rgb, measured_l, measured_c, measured_h, ratio, relative)
    return None if best is None else best[1:]


def kotlin(rgb):
    return f"Color(0xFF{rgb[0]:02X}{rgb[1]:02X}{rgb[2]:02X})"


def check(failures, condition, message):
    if not condition:
        failures.append(message)


def main():
    failures = []
    samples = hues()
    labels = [hue_label(hue) for hue in samples]
    check(failures, labels == ["25", "71.7", "118.3", "165", "211.7", "258.3", "305"], f"hues {labels}")
    gaps = [samples[index + 1] - samples[index] for index in range(HUE_COUNT - 1)]
    check(failures, all(abs(gap - gaps[0]) < 1e-9 for gap in gaps), "hues are not equally spaced")

    white_l, white_c, _ = oklch_of((255, 255, 255))
    check(failures, abs(white_l - 1) < 0.002 and white_c < 0.002, "sRGB white is not OKLCH white")
    black_l, _, _ = oklch_of((0, 0, 0))
    check(failures, black_l < 0.002, "sRGB black is not OKLCH black")

    roles = (
        ("light", LIGHT_CARD, LIGHT_SOFT_C, (0.85, 0.96), 0.90, LIGHT_SOLID_C, (0.36, 0.54), 0.46),
        ("dark", DARK_CARD, DARK_SOFT_C, (0.29, 0.42), 0.36, DARK_SOLID_C, (0.74, 0.86), 0.80),
    )
    themes = {}
    for name, card, soft_c, soft_band, soft_target, solid_c, solid_band, solid_target in roles:
        pairs = []
        for hue in samples:
            soft = fit(card, hue, soft_c, soft_band, soft=True, target_lightness=soft_target)
            if soft is None:
                failures.append(f"{name} soft hue {hue_label(hue)}: no color passed")
                continue
            solid = fit(soft[0], hue, solid_c, solid_band, soft=False, target_lightness=solid_target)
            if solid is None:
                failures.append(f"{name} solid hue {hue_label(hue)}: no color passed")
                continue
            pairs.append((soft, solid))
        themes[name] = pairs

    for name, pairs in themes.items():
        if len(pairs) != HUE_COUNT:
            continue
        check(failures, max(item[2] for item, _ in pairs) - min(item[2] for item, _ in pairs) <= 0.012,
              f"{name} soft chroma is uneven")
        check(failures, max(item[2] for _, item in pairs) - min(item[2] for _, item in pairs) <= 0.008,
              f"{name} solid chroma is uneven")
        for index, ((soft, soft_l, soft_c, soft_h, soft_ratio, soft_rel),
                    (solid, solid_l, solid_c, solid_h, solid_ratio, _)) in enumerate(pairs):
            label = labels[index]
            check(failures, 1.13 <= soft_ratio <= 1.5, f"{name} {label} soft contrast {soft_ratio:.3f}")
            check(failures, soft_rel <= 0.2, f"{name} {label} soft C/L {soft_rel:.3f}")
            check(failures, solid_ratio >= 4.5, f"{name} {label} text contrast {solid_ratio:.2f}")
            check(failures, hue_delta(soft_h, samples[index]) <= 2, f"{name} {label} soft hue {soft_h:.1f}")
            check(failures, hue_delta(solid_h, samples[index]) <= 2, f"{name} {label} solid hue {solid_h:.1f}")
            if name == "dark":
                check(failures, 0.30 <= soft_l <= 0.40, f"dark {label} soft L {soft_l:.3f}")
                check(failures, 0.1 <= soft_rel <= 0.2, f"dark {label} soft C/L {soft_rel:.3f}")
                check(failures, luminance(solid) > luminance(soft), f"dark {label} text is not lighter than its fill")
            else:
                check(failures, 0.85 <= soft_l <= 0.95, f"light {label} soft L {soft_l:.3f}")
                check(failures, 0.055 <= soft_c <= 0.09, f"light {label} soft C {soft_c:.3f}")
                check(failures, luminance(solid) < luminance(soft), f"light {label} text is not darker than its fill")

    if failures:
        for message in failures:
            print(message, file=sys.stderr)
        return 1

    for name in ("light", "dark"):
        print(f"{name} months")
        for (soft, _, _, _, _, _), (solid, _, _, _, _, _) in themes[name]:
            print(f"    {kotlin(soft)} to {kotlin(solid)},")
    return 0


if __name__ == "__main__":
    sys.exit(main())

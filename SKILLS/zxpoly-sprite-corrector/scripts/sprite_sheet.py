#!/usr/bin/env python3
"""Prepare a sprite sheet for the ZX-Poly Sprite Corrector and read it back.

`prepare` packs game sprites into a row-major picture and writes a plan.
Open the byte file in the editor, call edit_sprite_sheet with the plan's
address, columns, and rows, then pass that same plan and the returned PNG
to `overlay`. The plan is the shared record between the two calls.
"""

import argparse
import json
import sys
from pathlib import Path

PALETTE = (
    (0, 0, 0), (0, 0, 190), (190, 0, 0), (190, 0, 190),
    (0, 190, 0), (0, 190, 190), (190, 190, 0), (190, 190, 190),
    (16, 16, 16), (0, 0, 255), (255, 0, 0), (255, 0, 255),
    (0, 255, 0), (0, 255, 255), (255, 255, 0), (255, 255, 255),
)
LAYOUTS = {
    "sprite16x16": {"width": 16, "height": 16, "stride": 32, "column_major": True},
    "sprite32x16": {"width": 32, "height": 16, "stride": 64, "column_major": True},
    "tile8": {"width": 8, "height": 8, "stride": 8, "column_major": False},
}
MAX_COLUMNS = 32
MAX_MEMORY_BYTES = 65536


def parse_address(text):
    return int(text, 0)


def nearest_index(rgb):
    red, green, blue = rgb[:3]
    return min(
        range(16),
        key=lambda index: (red - PALETTE[index][0]) ** 2
        + (green - PALETTE[index][1]) ** 2
        + (blue - PALETTE[index][2]) ** 2,
    )


def source_pixel(layout, x, y):
    if layout["column_major"]:
        byte_index = (x // 8) * layout["height"] + y
    else:
        byte_index = y * (layout["width"] // 8) + x // 8
    return byte_index, 7 - (x % 8)


def sprite_bits(ram, layout, address, executed):
    bits = []
    for y in range(layout["height"]):
        for x in range(layout["width"]):
            byte_index, bit = source_pixel(layout, x, y)
            source = address + byte_index
            if source in executed or not ((ram[source] >> bit) & 1):
                continue
            bits.append((x, y, byte_index, bit))
    return bits


def selected_ids(arguments):
    if arguments.ids:
        return [int(part, 0) for part in arguments.ids.split(",") if part.strip()]
    return list(range(arguments.count))


def load_executed(path):
    if path is None:
        return set()
    found = set()
    for line in Path(path).read_text().splitlines():
        text = line.strip()
        if text:
            found.add(int(text, 0))
    return found


def paint_sprite(sheet_bytes, columns, origin_x, origin_y, bits):
    for x, y, _byte_index, _bit in bits:
        pixel_x = origin_x + x
        pixel_y = origin_y + y
        sheet_bytes[pixel_y * columns + pixel_x // 8] |= 1 << (7 - (pixel_x % 8))


def encode_planes(sheet_bytes, columns, placements, colors, width, height):
    mask = bytearray(len(sheet_bytes))
    planes = [bytearray(len(sheet_bytes)) for _ in range(4)]
    shifts = (4, 2, 1, 8)
    for placement in placements:
        color = colors[placement["id"]]
        for y in range(height):
            for x in range(width):
                pixel_x = placement["x"] + x
                pixel_y = placement["y"] + y
                byte_index = pixel_y * columns + pixel_x // 8
                bit = 0x80 >> (pixel_x % 8)
                if not (sheet_bytes[byte_index] & bit):
                    continue
                mask[byte_index] |= bit
                for plane, shift in enumerate(shifts):
                    if color & shift:
                        planes[plane][byte_index] |= bit
    return mask, planes


def pack_placed(layout, columns, placed_rows):
    per_sheet = (MAX_MEMORY_BYTES // columns) // layout["height"]
    if per_sheet < 1:
        raise SystemExit("A sprite row does not fit in 64KB")
    sheets = []
    for start in range(0, len(placed_rows), per_sheet):
        chunk = placed_rows[start:start + per_sheet]
        rows = len(chunk) * layout["height"]
        sheet_bytes = bytearray(columns * rows)
        placements = []
        for row_index, row in enumerate(chunk):
            for sprite_id, address, bits, column in row:
                origin_x = column * layout["width"]
                origin_y = row_index * layout["height"]
                placements.append({
                    "id": sprite_id,
                    "source": address,
                    "x": origin_x,
                    "y": origin_y,
                })
                paint_sprite(sheet_bytes, columns, origin_x, origin_y, bits)
        if placements:
            sheets.append({
                "editAddress": 0,
                "columns": columns,
                "rows": rows,
                "mode": "256x192",
                "zxScreen": False,
                "placements": placements,
                "bytes": bytes(sheet_bytes),
            })
    return sheets


def pack_sheets(ram, layout, base, ids, executed):
    across = MAX_COLUMNS // (layout["width"] // 8)
    placed_rows = []
    row = []
    for sprite_id in ids:
        address = base + sprite_id * layout["stride"]
        bits = sprite_bits(ram, layout, address, executed)
        if not bits:
            continue
        if len(row) == across:
            placed_rows.append(row)
            row = []
        row.append((sprite_id, address, bits, len(row)))
    if row:
        placed_rows.append(row)
    columns = across * (layout["width"] // 8)
    return across, pack_placed(layout, columns, placed_rows)


def pack_explicit_rows(ram, layout, base, row_texts, executed):
    parsed = []
    for text in row_texts:
        row_ids = [int(part, 0) for part in text.split(",") if part.strip()]
        if row_ids:
            parsed.append(row_ids)
    if not parsed:
        raise SystemExit("No sprite rows to edit")
    across = max(len(row) for row in parsed)
    byte_width = layout["width"] // 8
    if across * byte_width > MAX_COLUMNS:
        raise SystemExit(f"A sprite row is wider than {MAX_COLUMNS} columns")
    placed_rows = []
    for row_ids in parsed:
        placed_rows.append([
            (sprite_id, base + sprite_id * layout["stride"],
             sprite_bits(ram, layout, base + sprite_id * layout["stride"], executed), column)
            for column, sprite_id in enumerate(row_ids)
        ])
    return across, pack_placed(layout, across * byte_width, placed_rows)


def command_prepare(arguments):
    ram = Path(arguments.ram).read_bytes()
    layout = LAYOUTS[arguments.layout]
    base = arguments.address
    executed = load_executed(arguments.executed)
    if arguments.row:
        across, sheets = pack_explicit_rows(ram, layout, base, arguments.row, executed)
    else:
        across, sheets = pack_sheets(ram, layout, base, selected_ids(arguments), executed)
    if not sheets:
        raise SystemExit("No sprite pixels to edit")

    plan_path = Path(arguments.output)
    stored = []
    for index, sheet in enumerate(sheets):
        byte_path = plan_path.with_name(f"{plan_path.stem}-{index}.bin")
        byte_path.write_bytes(sheet["bytes"])
        stored.append({
            "editAddress": sheet["editAddress"],
            "columns": sheet["columns"],
            "rows": sheet["rows"],
            "bytes": byte_path.name,
            "mode": sheet["mode"],
            "zxScreen": sheet["zxScreen"],
            "placements": sheet["placements"],
        })
    plan = {
        "sourceAddress": base,
        "layout": arguments.layout,
        "mode": "256x192",
        "zxScreen": False,
        "across": across,
        "sheets": stored,
    }
    plan_path.write_text(json.dumps(plan, indent=2) + "\n")
    print(json.dumps({
        "plan": str(plan_path),
        "sheets": [
            {
                "bytes": item["bytes"],
                "address": item["editAddress"],
                "columns": item["columns"],
                "rows": item["rows"],
                "mode": item["mode"],
                "zxScreen": item["zxScreen"],
                "sprites": len(item["placements"]),
            }
            for item in stored
        ],
    }, indent=2))


def sheet_colors(plan, sheet, image, sheet_bytes):
    from PIL import Image
    layout = LAYOUTS[plan["layout"]]
    picture = Image.open(image).convert("RGB")
    expected = (sheet["columns"] * 8, sheet["rows"])
    if picture.size != expected:
        raise SystemExit(
            f"{image} is {picture.size[0]}x{picture.size[1]}, expected {expected[0]}x{expected[1]}")
    colors = {}
    for placement in sheet["placements"]:
        pixels = {}
        for y in range(layout["height"]):
            for x in range(layout["width"]):
                pixel_x = placement["x"] + x
                pixel_y = placement["y"] + y
                byte_in_sheet = pixel_y * sheet["columns"] + pixel_x // 8
                if not ((sheet_bytes[byte_in_sheet] >> (7 - pixel_x % 8)) & 1):
                    continue
                byte_index, bit = source_pixel(layout, x, y)
                pixels[(byte_index, bit)] = nearest_index(picture.getpixel((pixel_x, pixel_y)))
        colors[placement["id"]] = pixels
    return colors


def command_overlay(arguments):
    from PIL import Image
    plan_path = Path(arguments.plan)
    plan = json.loads(plan_path.read_text())
    layout = LAYOUTS[plan["layout"]]
    if len(arguments.images) != len(plan["sheets"]):
        raise SystemExit(
            f"Expected {len(plan['sheets'])} edited image(s), got {len(arguments.images)}")

    colors = {}
    for sheet, image in zip(plan["sheets"], arguments.images):
        sheet_bytes = (plan_path.parent / sheet["bytes"]).read_bytes()
        colors.update(sheet_colors(plan, sheet, image, sheet_bytes))

    last_id = max(colors)
    overlay = Image.new("RGBA", (layout["stride"] * 8, last_id + 1), (0, 0, 0, 0))
    for sprite_id, pixels in colors.items():
        for (byte_index, bit), color in pixels.items():
            overlay.putpixel(
                (byte_index * 8 + (7 - bit), sprite_id),
                PALETTE[color] + (255,),
            )
    overlay.save(arguments.output)
    print(json.dumps({
        "overlay": arguments.output,
        "pasteAddress": plan["sourceAddress"],
        "columns": layout["stride"],
        "rows": last_id + 1,
        "sprites": len(colors),
    }, indent=2))


def build_parser():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)

    prepare = commands.add_parser("prepare", help="Pack sprites into an editor sheet and a plan")
    prepare.add_argument("ram")
    prepare.add_argument("--address", type=parse_address, required=True)
    prepare.add_argument("--layout", required=True, choices=tuple(LAYOUTS))
    prepare.add_argument("--count", type=parse_address, default=1)
    prepare.add_argument("--ids", help="Comma-separated sprite ids to include")
    prepare.add_argument("--row", action="append", default=[],
                         help="Comma-separated sprite ids placed together on one sheet row")
    prepare.add_argument("--executed", help="Trace file of addresses that must stay unpainted")
    prepare.add_argument("-o", "--output", required=True, help="Plan JSON path")
    prepare.set_defaults(func=command_prepare)

    overlay = commands.add_parser("overlay", help="Turn edited sheet PNGs back into game-memory colors")
    overlay.add_argument("plan")
    overlay.add_argument("images", nargs="+")
    overlay.add_argument("-o", "--output", required=True)
    overlay.set_defaults(func=command_overlay)
    return parser


def main(argv):
    arguments = build_parser().parse_args(argv)
    arguments.func(arguments)


if __name__ == "__main__":
    main(sys.argv[1:])

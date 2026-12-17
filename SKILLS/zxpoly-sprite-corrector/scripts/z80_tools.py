#!/usr/bin/env python3
"""Decode, disassemble, trace, and render ZX Spectrum Z80 snapshot RAM.

Use this instead of writing a new snapshot decoder or disassembler.
Executed addresses printed by `trace` are instruction bytes: do not recolor them.
"""

import argparse
import subprocess
import sys
import tempfile
from pathlib import Path

PALETTE = (
    (0, 0, 0), (0, 0, 190), (190, 0, 0), (190, 0, 190),
    (0, 190, 0), (0, 190, 190), (190, 190, 0), (190, 190, 190),
    (16, 16, 16), (0, 0, 255), (255, 0, 0), (255, 0, 255),
    (0, 255, 0), (0, 255, 255), (255, 255, 0), (255, 255, 255),
)

# Unprefixed instruction length. Prefixes DD/FD/CB/ED are handled separately.
LENGTH = bytearray(256)
for _opcode in range(256):
    LENGTH[_opcode] = 1
for _opcode in (0x01, 0x11, 0x21, 0x22, 0x2A, 0x31, 0x32, 0x3A,
                0xC2, 0xC3, 0xC4, 0xCA, 0xCC, 0xCD,
                0xD2, 0xD4, 0xDA, 0xDC, 0xE2, 0xE4, 0xEA, 0xEC,
                0xF2, 0xF4, 0xFA, 0xFC):
    LENGTH[_opcode] = 3
for _opcode in (0x06, 0x0E, 0x10, 0x16, 0x18, 0x1E, 0x20, 0x26, 0x28, 0x2E,
                0x30, 0x36, 0x38, 0x3E, 0xC6, 0xCE, 0xD3, 0xD6, 0xDB, 0xDE,
                0xE6, 0xEE, 0xF6, 0xFE):
    LENGTH[_opcode] = 2

INDEX_DISPLACEMENT = {
    0x34, 0x35, 0x36, 0x46, 0x4E, 0x56, 0x5E, 0x66, 0x6E,
    0x70, 0x71, 0x72, 0x73, 0x74, 0x75, 0x77, 0x7E,
    0x86, 0x8E, 0x96, 0x9E, 0xA6, 0xAE, 0xB6, 0xBE,
}
ED_LONG = {0x43, 0x4B, 0x53, 0x5B, 0x73, 0x7B}
STOP = {0xC9, 0xE9, 0xC7, 0xCF, 0xD7, 0xDF, 0xE7, 0xEF, 0xF7, 0xFF}
ABSOLUTE = {0xC2, 0xC3, 0xCA, 0xD2, 0xDA, 0xE2, 0xEA, 0xF2, 0xFA,
            0xC4, 0xCC, 0xCD, 0xD4, 0xDC, 0xE4, 0xEC, 0xF4, 0xFC}
RELATIVE = {0x10, 0x18, 0x20, 0x28, 0x30, 0x38}
TERMINAL = {0xC3, 0x18, 0xC9, 0xE9, 0xC7, 0xCF, 0xD7, 0xDF, 0xE7, 0xEF, 0xF7, 0xFF}


def parse_address(text):
    return int(text, 0)


def decompress_block(block):
    output = bytearray()
    index = 0
    limit = len(block)
    while index < limit:
        if (block[index] == 0x00 and index + 3 < limit and block[index + 1] == 0xED
                and block[index + 2] == 0xED and block[index + 3] == 0x00):
            break
        if block[index] == 0xED and index + 1 < limit and block[index + 1] == 0xED:
            output.extend([block[index + 3]] * block[index + 2])
            index += 4
        else:
            output.append(block[index])
            index += 1
    return bytes(output)


def decode_z80(payload):
    """Return 65536 bytes. 48K RAM is placed at #4000. Other machines raise."""
    if len(payload) < 30:
        raise ValueError("File is too short to be a Z80 snapshot")
    if payload[6] | (payload[7] << 8):
        raise ValueError("Z80 v1 snapshots are not decoded by this tool")
    extra = payload[30] | (payload[31] << 8)
    hardware = payload[34]
    if hardware != 0:
        raise ValueError(f"Only 48K snapshots are decoded (hardware byte is {hardware:#04x})")
    position = 32 + extra
    pages = {}
    while position + 3 <= len(payload):
        length = payload[position] | (payload[position + 1] << 8)
        page = payload[position + 2]
        position += 3
        if length == 0xFFFF:
            pages[page] = payload[position:position + 16384]
            position += 16384
        else:
            pages[page] = decompress_block(payload[position:position + length])
            position += length
    ram = bytearray(65536)
    for page, base in ((8, 0x4000), (4, 0x8000), (5, 0xC000)):
        block = pages.get(page)
        if block is None or len(block) != 16384:
            raise ValueError(f"48K page {page} is missing or not 16384 bytes")
        ram[base:base + 16384] = block
    return bytes(ram)


def instruction_length(ram, address):
    opcode = ram[address]
    if opcode == 0xCB:
        return 2
    if opcode == 0xED:
        return 4 if ram[address + 1] in ED_LONG else 2
    if opcode in (0xDD, 0xFD):
        second = ram[address + 1]
        if second == 0xCB:
            return 4
        if second in INDEX_DISPLACEMENT:
            return 4 if second == 0x36 else 3
        return 1 + LENGTH[second]
    return LENGTH[opcode]


def word(ram, address):
    return ram[address] | (ram[address + 1] << 8)


def relative(address, displacement):
    return (address + 2 + ((displacement ^ 128) - 128)) & 0xFFFF


def trace(ram, roots, ignore_calls):
    """Recursive descent. Returns the set of fetched instruction addresses."""
    visited = set()
    pending = list(roots)
    while pending:
        address = pending.pop()
        steps = 0
        while 0 <= address <= 0xFFFF and address not in visited and steps < 20000:
            steps += 1
            visited.add(address)
            opcode = ram[address]
            length = instruction_length(ram, address)
            if opcode in ABSOLUTE and length >= 3:
                target = word(ram, address + 1)
                if not (opcode == 0xCD and target in ignore_calls):
                    pending.append(target)
            elif opcode in RELATIVE:
                pending.append(relative(address, ram[address + 1]))
            if opcode in TERMINAL:
                break
            address += length
    return visited


IO_ED = {
    0x40, 0x48, 0x50, 0x58, 0x60, 0x68, 0x70, 0x78,
    0x41, 0x49, 0x51, 0x59, 0x61, 0x69, 0x71, 0x79,
}


def loads_io_port(ram, address):
    """LD rr,nn followed by IN/OUT (C) names a port, not a memory address."""
    length = instruction_length(ram, address)
    follow = address + length
    opcode = ram[follow]
    if opcode in (0xD3, 0xDB):
        return True
    return opcode == 0xED and ram[follow + 1] in IO_ED


def immediate_targets(ram, visited):
    rows = []
    for address in sorted(visited):
        opcode = ram[address]
        length = instruction_length(ram, address)
        if opcode in (0x01, 0x11, 0x21) and loads_io_port(ram, address):
            continue
        if opcode in ABSOLUTE and length >= 3:
            rows.append((address, opcode, word(ram, address + 1)))
        elif opcode in (0x21, 0x11, 0x01, 0x31, 0x22, 0x2A, 0x32, 0x3A) and length >= 3:
            rows.append((address, opcode, word(ram, address + 1)))
    return rows


def disassemble(ram, origin, length):
    blob = ram[origin:origin + length]
    with tempfile.NamedTemporaryFile() as temporary:
        temporary.write(blob)
        temporary.flush()
        result = subprocess.run(
            ["z80dasm", "-g", f"{origin:#06x}", "-a", temporary.name],
            check=False, capture_output=True, text=True)
    if result.returncode != 0 and not result.stdout:
        raise RuntimeError(result.stderr.strip() or "z80dasm failed")
    lines = [line for line in result.stdout.splitlines() if not line.startswith(";")]
    warning = [line for line in result.stderr.splitlines() if line and "8080" not in line]
    return "\n".join(lines + warning)


def render_image(ram, address, layout, count, scale):
    from PIL import Image
    sprites = []

    def blank(width, height):
        return Image.new("1", (width, height), 0)

    def plot_linear(image, base, columns, rows):
        pixels = image.load()
        for row in range(rows):
            for column in range(columns):
                byte = ram[base + row * columns + column]
                for bit in range(8):
                    pixels[column * 8 + bit, row] = (byte >> (7 - bit)) & 1

    if layout == "sprite16x16":
        width, height, stride, columns, rows = 16, 16, 32, 2, 16
        for index in range(count):
            image = blank(width, height)
            pixels = image.load()
            base = address + index * stride
            for column in range(columns):
                for row in range(rows):
                    byte = ram[base + column * rows + row]
                    for bit in range(8):
                        pixels[column * 8 + bit, row] = (byte >> (7 - bit)) & 1
            sprites.append(image)
    elif layout == "sprite32x16":
        for index in range(count):
            image = blank(32, 16)
            pixels = image.load()
            base = address + index * 64
            for column in range(4):
                for row in range(16):
                    byte = ram[base + column * 16 + row]
                    for bit in range(8):
                        pixels[column * 8 + bit, row] = (byte >> (7 - bit)) & 1
            sprites.append(image)
    elif layout == "tile8":
        for index in range(count):
            image = blank(8, 8)
            plot_linear(image, address + index * 8, 1, 8)
            sprites.append(image)
    elif layout == "zx-third":
        image = blank(256, 64)
        pixels = image.load()
        for y in range(64):
            for column in range(32):
                offset = ((y & 7) << 8) | ((y & 0x38) << 2) | column
                byte = ram[address + offset]
                for bit in range(8):
                    pixels[column * 8 + bit, y] = (byte >> (7 - bit)) & 1
        sprites.append(image)
    else:
        raise ValueError(f"Unknown layout {layout}")

    if layout == "zx-third":
        sheet = sprites[0]
    else:
        cell_w = sprites[0].width + 4
        cell_h = sprites[0].height + 4
        across = 8 if len(sprites) > 8 else len(sprites)
        down = (len(sprites) + across - 1) // across
        sheet = Image.new("1", (across * cell_w, down * cell_h), 0)
        for index, sprite in enumerate(sprites):
            sheet.paste(sprite, ((index % across) * cell_w, (index // across) * cell_h))
    if scale != 1:
        sheet = sheet.resize((sheet.width * scale, sheet.height * scale), Image.NEAREST)
    return sheet


def command_decode(arguments):
    ram = decode_z80(Path(arguments.snapshot).read_bytes())
    Path(arguments.output).write_bytes(ram)
    print(f"wrote {arguments.output} ({len(ram)} bytes), PC field is not applied")


def command_disasm(arguments):
    ram = Path(arguments.ram).read_bytes()
    print(disassemble(ram, arguments.org, arguments.length))


def command_trace(arguments):
    ram = Path(arguments.ram).read_bytes()
    visited = trace(ram, arguments.root, set(arguments.ignore_call))
    lines = [f"{address:#06x}" for address in sorted(visited)]
    text = "\n".join(lines) + "\n"
    if arguments.output:
        Path(arguments.output).write_text(text)
    print(f"executed {len(visited)} addresses", file=sys.stderr)
    if arguments.print:
        sys.stdout.write(text)


def command_pointers(arguments):
    ram = Path(arguments.ram).read_bytes()
    visited = trace(ram, arguments.root, set(arguments.ignore_call))
    start, end = arguments.range
    names = {0xCD: "call", 0xC3: "jp", 0x21: "ld hl", 0x11: "ld de", 0x01: "ld bc",
             0x31: "ld sp", 0x22: "ld (nn),hl", 0x2A: "ld hl,(nn)", 0x32: "ld (nn),a",
             0x3A: "ld a,(nn)"}
    for address, opcode, target in immediate_targets(ram, visited):
        if start <= target < end:
            print(f"{address:#06x} {names.get(opcode, f'op {opcode:02X}')}, {target:#06x}")


def command_render(arguments):
    ram = Path(arguments.ram).read_bytes()
    image = render_image(ram, arguments.address, arguments.layout, arguments.count, arguments.scale)
    image.save(arguments.output)
    print(f"wrote {arguments.output} {image.size[0]}x{image.size[1]}")


def build_parser():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)

    decode = commands.add_parser("decode", help="Decode a 48K Z80 v2/v3 snapshot to a 64K RAM image")
    decode.add_argument("snapshot")
    decode.add_argument("-o", "--output", required=True)
    decode.set_defaults(func=command_decode)

    disasm = commands.add_parser("disasm", help="Disassemble a RAM slice with z80dasm")
    disasm.add_argument("ram")
    disasm.add_argument("--org", type=parse_address, required=True)
    disasm.add_argument("--length", type=parse_address, default=64)
    disasm.set_defaults(func=command_disasm)

    tracer = commands.add_parser("trace", help="List instruction addresses reached from roots")
    tracer.add_argument("ram")
    tracer.add_argument("--root", type=parse_address, action="append", required=True)
    tracer.add_argument("--ignore-call", type=parse_address, action="append", default=[])
    tracer.add_argument("-o", "--output")
    tracer.add_argument("--print", action="store_true")
    tracer.set_defaults(func=command_trace)

    pointers = commands.add_parser("pointers", help="Print traced immediates that land in a range")
    pointers.add_argument("ram")
    pointers.add_argument("--root", type=parse_address, action="append", required=True)
    pointers.add_argument("--ignore-call", type=parse_address, action="append", default=[])
    pointers.add_argument("--range", required=True,
                          help="start:end, for example 0xC000:0xD000")
    pointers.set_defaults(func=command_pointers)

    render = commands.add_parser("render", help="Draw sprite, tile, or ZX-third graphics")
    render.add_argument("ram")
    render.add_argument("--address", type=parse_address, required=True)
    render.add_argument("--layout", required=True,
                        choices=("sprite16x16", "sprite32x16", "tile8", "zx-third"))
    render.add_argument("--count", type=parse_address, default=1)
    render.add_argument("--scale", type=int, default=2)
    render.add_argument("-o", "--output", required=True)
    render.set_defaults(func=command_render)
    return parser


def main(argv):
    parser = build_parser()
    arguments = parser.parse_args(argv)
    if arguments.command == "pointers":
        start, end = arguments.range.split(":")
        arguments.range = (parse_address(start), parse_address(end))
    arguments.func(arguments)


if __name__ == "__main__":
    main(sys.argv[1:])

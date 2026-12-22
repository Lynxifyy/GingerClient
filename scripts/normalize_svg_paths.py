#!/usr/bin/env python3
"""Normalise SVG path data embedded in Kotlin sources.

Design tools emit compact arc syntax such as ``a9 9 0 1117 0`` where the two
flags and the following coordinate run together. Compose's ``PathParser`` reads
flags as numbers, so those runs are parsed as one huge number and the icon draws
as a stray stroke. This rewrites every path with explicit single spaces and
single-character flags, then leaves the rest of the file untouched.

Usage: python3 scripts/normalize_svg_paths.py <file.kt> [...]
"""
from __future__ import annotations

import re
import sys

ARITY = {
    "M": 2, "L": 2, "H": 1, "V": 1, "C": 6, "S": 4, "Q": 4, "T": 2, "A": 7, "Z": 0,
}

NUMBER = re.compile(r"[+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?")
COMMAND = re.compile(r"[MmLlHhVvCcSsQqTtAaZz]")


class PathError(ValueError):
    pass


def _read_number(text: str, i: int) -> tuple[float, int]:
    m = NUMBER.match(text, i)
    if not m:
        raise PathError(f"expected number at {i}: {text[i:i + 12]!r}")
    return float(m.group()), m.end()


def _read_flag(text: str, i: int) -> tuple[int, int]:
    if i >= len(text) or text[i] not in "01":
        raise PathError(f"expected arc flag at {i}: {text[i:i + 12]!r}")
    return int(text[i]), i + 1


def _skip_separators(text: str, i: int) -> int:
    while i < len(text) and text[i] in " ,\t\r\n":
        i += 1
    return i


def parse(path: str) -> list[tuple[str, list[str]]]:
    """Return [(command, params)] with params formatted as plain strings."""
    out: list[tuple[str, list[str]]] = []
    i = _skip_separators(path, 0)
    while i < len(path):
        m = COMMAND.match(path, i)
        if not m:
            raise PathError(f"expected command at {i}: {path[i:i + 12]!r}")
        cmd = m.group()
        i = _skip_separators(path, m.end())
        arity = ARITY[cmd.upper()]
        if arity == 0:
            out.append((cmd, []))
            continue
        first = True
        while True:
            params: list[str] = []
            for slot in range(arity):
                is_flag = cmd.upper() == "A" and slot in (3, 4)
                if is_flag:
                    value, i = _read_flag(path, i)
                    params.append(str(value))
                else:
                    value, i = _read_number(path, i)
                    params.append(_num(value))
                if slot != arity - 1:
                    i = _skip_separators(path, i)
            out.append((cmd if first else _implicit(cmd), params))
            first = False
            j = _skip_separators(path, i)
            nxt = COMMAND.match(path, j)
            if nxt or j >= len(path):
                i = j
                break
            i = j
    return out


def _implicit(cmd: str) -> str:
    # A repeated moveto is a lineto; everything else repeats verbatim.
    return "L" if cmd == "M" else "l" if cmd == "m" else cmd


def _num(value: float) -> str:
    if value == int(value):
        return str(int(value))
    return f"{value:.6f}".rstrip("0").rstrip(".")


def emit(nodes: list[tuple[str, list[str]]]) -> str:
    parts = []
    for cmd, params in nodes:
        parts.append(cmd + (" " + " ".join(params) if params else ""))
    return " ".join(parts)


def normalise(path: str) -> str:
    return emit(parse(path))


PATH_CHARS = "MmLlHhVvCcSsQqTtAaZz0-9eE .,+\\-"
LITERAL = re.compile(r'"([MmLlHhVvCcSsQqTtAaZz][' + PATH_CHARS + r']*)"')


def rewrite_source(text: str) -> tuple[str, int]:
    changed = 0

    def repl(m: re.Match) -> str:
        nonlocal changed
        original = m.group(1)
        try:
            fixed = normalise(original)
        except PathError:
            return m.group(0)
        if fixed != original:
            changed += 1
        return f'"{fixed}"'

    return LITERAL.sub(repl, text), changed


def main(argv: list[str]) -> int:
    if len(argv) < 2:
        print(__doc__)
        return 2
    total = 0
    for name in argv[1:]:
        with open(name, encoding="utf-8") as handle:
            source = handle.read()
        fixed, changed = rewrite_source(source)
        if changed:
            with open(name, "w", encoding="utf-8") as handle:
                handle.write(fixed)
        total += changed
        print(f"{name}: {changed} path(s) normalised")
    return 0 if total or True else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))

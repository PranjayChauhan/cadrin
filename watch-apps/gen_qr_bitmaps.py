"""Pure-Python QR Code (Version 2-L, 25x25 modules) bitmap generator for Cadrin watch apps.
Produces crisp 175x175 (7 px/module) pure #000000 on #FFFFFF PNGs inside whatsapp/bitmaps/ and
telegram/bitmaps/ encoding 'https://cadrin.dev/wa' and 'https://cadrin.dev/tg' with Reed-Solomon ECC.
"""
from pathlib import Path
from PIL import Image, ImageDraw

# GF(256) with primitive polynomial 0x11d (285)
GF_EXP = [0] * 512
GF_LOG = [0] * 256
x = 1
for i in range(255):
    GF_EXP[i] = x
    GF_LOG[x] = i
    x <<= 1
    if x & 0x100:
        x ^= 0x11D
for i in range(255, 512):
    GF_EXP[i] = GF_EXP[i - 255]


def gf_mul(a: int, b: int) -> int:
    if a == 0 or b == 0:
        return 0
    return GF_EXP[GF_LOG[a] + GF_LOG[b]]


def rs_generator(degree: int) -> list[int]:
    poly = [1]
    for i in range(degree):
        nxt = [0] * (len(poly) + 1)
        g = GF_EXP[i]
        for j, p in enumerate(poly):
            nxt[j] ^= p
            nxt[j + 1] ^= gf_mul(p, g)
        poly = nxt
    return poly


def rs_encode(data: list[int], ec_len: int) -> list[int]:
    gen = rs_generator(ec_len)
    res = list(data) + [0] * ec_len
    for i in range(len(data)):
        coef = res[i]
        if coef != 0:
            for j in range(1, len(gen)):
                res[i + j] ^= gf_mul(gen[j], coef)
    return res[len(data):]


def bch_format(data_bits: int) -> int:
    # Format info: 5 bits data + 10 bits BCH, masked with 0x5412
    d = data_bits << 10
    gen = 0x537
    for i in range(4, -1, -1):
        if d & (1 << (i + 10)):
            d ^= gen << i
    return ((data_bits << 10) | d) ^ 0x5412


def make_qr_v2_matrix(text: str) -> list[list[bool]]:
    # Version 2-L: 25x25 modules, 34 data codewords, 10 EC codewords (<= 32 byte payload)
    raw = text.encode("utf-8")
    assert len(raw) <= 32, f"Payload too long for V2-L: {len(raw)}"

    bits: list[int] = []

    def push_bits(val: int, count: int):
        for b in range(count - 1, -1, -1):
            bits.append((val >> b) & 1)

    push_bits(0b0100, 4)  # Byte mode
    push_bits(len(raw), 8)
    for byte in raw:
        push_bits(byte, 8)
    # Terminator (up to 4 zero bits)
    total_data_bits = 34 * 8
    for _ in range(min(4, total_data_bits - len(bits))):
        bits.append(0)
    while len(bits) % 8 != 0:
        bits.append(0)
    data_cw = []
    for i in range(0, len(bits), 8):
        b = 0
        for j in range(8):
            b = (b << 1) | bits[i + j]
        data_cw.append(b)
    pad_bytes = [0xEC, 0x11]
    idx = 0
    while len(data_cw) < 34:
        data_cw.append(pad_bytes[idx % 2])
        idx += 1

    ec_cw = rs_encode(data_cw, 10)
    all_cw = data_cw + ec_cw
    stream = []
    for cw in all_cw:
        for b in range(7, -1, -1):
            stream.append((cw >> b) & 1)
    # Version 2 remainder bits = 7
    stream.extend([0] * 7)

    size = 25
    mat = [[False] * size for _ in range(size)]
    reserved = [[False] * size for _ in range(size)]

    def set_mod(r: int, c: int, val: bool):
        mat[r][c] = val
        reserved[r][c] = True

    def place_finder(r0: int, c0: int):
        for r in range(-1, 8):
            for c in range(-1, 8):
                rr, cc = r0 + r, c0 + c
                if 0 <= rr < size and 0 <= cc < size:
                    in_outer = 0 <= r <= 6 and 0 <= c <= 6
                    on_border = r in (0, 6) or c in (0, 6)
                    in_inner = 2 <= r <= 4 and 2 <= c <= 4
                    set_mod(rr, cc, in_outer and (on_border or in_inner))

    place_finder(0, 0)
    place_finder(0, size - 7)
    place_finder(size - 7, 0)

    # Alignment pattern at (18, 18) for Version 2
    for dr in range(-2, 3):
        for dc in range(-2, 3):
            v = abs(dr) == 2 or abs(dc) == 2 or (dr == 0 and dc == 0)
            set_mod(18 + dr, 18 + dc, v)

    # Timing patterns
    for i in range(8, size - 8):
        v = (i % 2) == 0
        set_mod(6, i, v)
        set_mod(i, 6, v)

    # Dark module
    set_mod(size - 8, 8, True)

    # Reserve format info areas
    for i in range(9):
        if i != 6:
            reserved[8][i] = True
            reserved[i][8] = True
    for i in range(8):
        reserved[8][size - 1 - i] = True
        reserved[size - 1 - i][8] = True

    # Place data bits
    bit_idx = 0
    col = size - 1
    up = True
    while col > 0:
        if col == 6:
            col -= 1
        rows = range(size - 1, -1, -1) if up else range(size)
        for row in rows:
            for dc in (0, -1):
                c = col + dc
                if not reserved[row][c]:
                    mat[row][c] = bool(stream[bit_idx]) if bit_idx < len(stream) else False
                    bit_idx += 1
        col -= 2
        up = not up

    # Evaluate masks 0..7 and pick lowest penalty
    def apply_mask(m_id: int) -> list[list[bool]]:
        out = [row[:] for row in mat]
        for r in range(size):
            for c in range(size):
                if reserved[r][c]:
                    continue
                cond = (
                    (r + c) % 2 == 0 if m_id == 0 else
                    r % 2 == 0 if m_id == 1 else
                    c % 3 == 0 if m_id == 2 else
                    (r + c) % 3 == 0 if m_id == 3 else
                    (r // 2 + c // 3) % 2 == 0 if m_id == 4 else
                    (r * c) % 2 + (r * c) % 3 == 0 if m_id == 5 else
                    ((r * c) % 2 + (r * c) % 3) % 2 == 0 if m_id == 6 else
                    ((r + c) % 2 + (r * c) % 3) % 2 == 0
                )
                if cond:
                    out[r][c] = not out[r][c]

        # Format info: EC level L (0b01) << 3 | m_id
        fmt = bch_format((0b01 << 3) | m_id)
        # Standard placement of 15 format bits (MSB 14 down to 0)
        coords_a = [(8, 0), (8, 1), (8, 2), (8, 3), (8, 4), (8, 5), (8, 7), (8, 8),
                    (7, 8), (5, 8), (4, 8), (3, 8), (2, 8), (1, 8), (0, 8)]
        coords_b = [(size - 1, 8), (size - 2, 8), (size - 3, 8), (size - 4, 8),
                    (size - 5, 8), (size - 6, 8), (size - 7, 8),
                    (8, size - 8), (8, size - 7), (8, size - 6), (8, size - 5),
                    (8, size - 4), (8, size - 3), (8, size - 2), (8, size - 1)]
        for k in range(15):
            bit = bool((fmt >> (14 - k)) & 1)
            ra, ca = coords_a[k]
            rb, cb = coords_b[k]
            out[ra][ca] = bit
            out[rb][cb] = bit
        return out

    def penalty(grid: list[list[bool]]) -> int:
        score = 0
        for r in range(size):
            run = 1
            for c in range(1, size):
                if grid[r][c] == grid[r][c - 1]:
                    run += 1
                    if run == 5:
                        score += 3
                    elif run > 5:
                        score += 1
                else:
                    run = 1
        for c in range(size):
            run = 1
            for r in range(1, size):
                if grid[r][c] == grid[r - 1][c]:
                    run += 1
                    if run == 5:
                        score += 3
                    elif run > 5:
                        score += 1
                else:
                    run = 1
        for r in range(size - 1):
            for c in range(size - 1):
                v = grid[r][c]
                if grid[r][c + 1] == v and grid[r + 1][c] == v and grid[r + 1][c + 1] == v:
                    score += 3
        return score

    best_grid = None
    best_pen = 10**9
    for m_id in range(8):
        g = apply_mask(m_id)
        p = penalty(g)
        if p < best_pen:
            best_pen = p
            best_grid = g
    return best_grid


def render_qr_png(url: str, out_path: Path):
    mat = make_qr_v2_matrix(url)
    n = len(mat)  # 25
    # Exact 175x175 pure black/white module matrix (7 px/module, 0 px wasted margin).
    # Watch app wraps this inside a 231x231 #FFFFFF card -> 28 px (4-module) quiet zone on all 4 sides.
    mod = 7
    img_sz = n * mod  # 175
    img = Image.new("RGB", (img_sz, img_sz), (255, 255, 255))
    d = ImageDraw.Draw(img)
    for r in range(n):
        for c in range(n):
            if mat[r][c]:
                x0 = c * mod
                y0 = r * mod
                d.rectangle((x0, y0, x0 + mod - 1, y0 + mod - 1), fill=(0, 0, 0))
    out_path.parent.mkdir(parents=True, exist_ok=True)
    img.save(out_path)


def main():
    root = Path(__file__).resolve().parent
    render_qr_png("cadrin://link/whatsapp", root / "whatsapp" / "bitmaps" / "qr_link.png")
    render_qr_png("cadrin://link/telegram", root / "telegram" / "bitmaps" / "qr_link.png")


if __name__ == "__main__":
    main()

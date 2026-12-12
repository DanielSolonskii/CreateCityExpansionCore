"""Draw the connected terrarium underside. Each 64px slot holds a 56px face and a mipmapping guard."""
from pathlib import Path

from PIL import Image


def draw_tile(mask, glass=False):
    sides = mask & 15
    corners = mask >> 4
    tile = Image.new("RGBA" if glass else "RGB", (64, 64))
    folded_edge = [(78, 92, 90), (149, 161, 155), (119, 134, 130), (110, 125, 121), (59, 73, 71)]
    ribs = [4, 10, 3, -7, -5, -1, 0, 0, 0, 0, 0, 0, 0, 1]
    for y in range(64):
        for x in range(64):
            u, v = (max(0, min(55, c - 4)) for c in (x, y))
            # North maps to the bottom of the downward-facing UV chart.
            distances = (55 - v, 55 - u, v, u)
            edge = 56
            for i, distance in enumerate(distances):
                if not sides & (1 << i):
                    edge = min(edge, distance)
                elif not corners & (1 << i):
                    # The two exterior folds meet here inside a re-entrant corner.
                    edge = min(edge, max(distance, distances[(i + 1) % 4]))
            if edge < len(folded_edge):
                color = folded_edge[edge]
                grain = ((u * 3 + v * 5) % 7) // 2 - 1
            elif glass:
                # Short detached reflections leave the seam through the centre of the pane clear.
                if 15 <= u <= 21 and u + v == 42 or 19 <= u <= 22 and u + v == 46:
                    tile.putpixel((x, y), (121, 169, 163, 255))
                continue
            else:
                color = (46, 57, 55)
                grain = ribs[u % 14] + ((u // 2 + v // 2) % 2)
            tile.putpixel((x, y), tuple(c + grain for c in color))
    return tile


if __name__ == "__main__":
    sheet = Image.new("RGB", (512, 512))
    lid = Image.new("RGBA", (512, 512))
    slot = 0
    for mask in range(256):
        sides = mask & 15
        possible_corners = sides & ((sides >> 1) | (sides << 3))
        if (mask >> 4) & ~possible_corners:
            continue
        sheet.paste(draw_tile(mask), (slot % 8 * 64, slot // 8 * 64))
        lid.paste(draw_tile(mask, glass=True), (slot % 8 * 64, slot // 8 * 64))
        slot += 1
    assert slot == 47
    root = Path(__file__).resolve().parents[1]
    sheet.save(root / "src/main/resources/assets/createcityexpansioncore/textures/block/terrarium_tray.png")
    lid.save(root / "src/main/resources/assets/createcityexpansioncore/textures/block/terrarium_lid.png")

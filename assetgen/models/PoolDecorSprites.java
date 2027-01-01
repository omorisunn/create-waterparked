import java.awt.image.BufferedImage;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Run from the repository root with java assetgen/models/PoolDecorSprites.java. */
class PoolDecorSprites {
    private static final int SIZE = 16;
    private static final int BRASS = 0xffc08143, GLEAM = 0xfff6d389, SHADE = 0xff70432e;

    // Clockwise edge bits starting at the top, as viewed from outside the pane.
    private static int window(int x, int y, int mask) {
        boolean top = (mask & 1) == 0, right = (mask & 2) == 0;
        boolean bottom = (mask & 4) == 0, left = (mask & 8) == 0;
        boolean endX = (left && x <= 1) || (right && x >= SIZE - 2);
        boolean endY = (top && y <= 1) || (bottom && y >= SIZE - 2);
        if (endX && endY) {
            if (x == 0 || x == SIZE - 1) return y == 0 || y == SIZE - 1 ? SHADE : BRASS;
            return y == 0 || y == SIZE - 1 ? GLEAM : 0xff388588;
        }
        if (endY) {
            if (y == 0 || y == SIZE - 1) return BRASS;
            return y == 1 ? SHADE : GLEAM;
        }
        if (endX) {
            if (x == 0 || x == SIZE - 1) return BRASS;
            return x == 1 ? SHADE : GLEAM;
        }
        if (x + y == 9 && x >= 4 && x <= 6) return 0xffc0ebe1;
        if ((x == 12 && y == 10) || (x == 11 && y == 11)) return 0xff74c3c8;
        return 0;
    }

    // Three distinct pennants on a single, double-sided ten-pixel hanging panel.
    private static BufferedImage pennants() {
        var flags = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        int[] dark = {0xffa53731, 0xff13767b, 0xffb57620};
        int[] color = {0xffeb6047, 0xff2fbdc4, 0xfff1b536};
        for (int flag = 0; flag < 3; flag++) {
            int center = switch (flag) { case 0 -> 2; case 1 -> 8; default -> 13; };
            int height = flag == 1 ? 10 : 8;
            for (int y = 0; y < height; y++) {
                int wide = y >= height - 2 ? 0 : y == 0 || y >= 4 ? 1 : 2;
                for (int offset = -wide; offset <= wide; offset++) {
                    int c = offset == -wide || y == 0 ? dark[flag] : color[flag];
                    if (y == 2) c = offset == -wide ? 0xffcdaf83 : 0xffffedbc;
                    flags.setRGB(center + offset, y, c);
                }
            }
        }
        return flags;
    }

    // The actual enamel opening spans x=1..14, y=3..12. Design at its native resolution.
    private static void sign(Path root, String name, int enamel, String... rows) throws Exception {
        var image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                int background = enamel;
                if (y == 3 || x == 1) background -= 0x101010;
                else if (x == 14 || y == 12) background -= 0x080808;
                image.setRGB(x, y, background);
            }
        }
        if (rows.length > 10) throw new IllegalArgumentException(name + " exceeds the enamel height");
        int firstY = (SIZE - rows.length) / 2;
        for (int y = 0; y < rows.length; y++) {
            String row = rows[y];
            if (row.length() > 14) throw new IllegalArgumentException(name + " exceeds the enamel width");
            int firstX = (SIZE - row.length()) / 2;
            for (int x = 0; x < row.length(); x++) {
                int color = switch (row.charAt(x)) {
                    case '#' -> 0xfffae5;
                    case 'o' -> 0xf0a642;
                    case '+' -> 0xda4433;
                    case '~' -> 0x6fd3de;
                    case '*' -> 0x11607b;
                    default -> 0;
                };
                if (color != 0) image.setRGB(firstX + x, firstY + y, color);
            }
        }
        ImageIO.write(image, "png", root.resolve("sign/" + name + ".png").toFile());
    }

    private static void signs(Path root) throws Exception {
        int blue = 0x27669a, teal = 0x25626e, ivory = 0xf0ebd7;
        sign(root, "ahead", blue,
            ".....##.....", "....####....", "...######...", "..########..",
            ".##########.", "....####....", "....####....", "....####....");
        sign(root, "right", blue,
            ".......#....", ".......##...", ".......###..", ".##########.",
            ".##########.", ".......###..", ".......##...", ".......#....");
        sign(root, "left", blue,
            "....#.......", "...##.......", "..###.......", ".##########.",
            ".##########.", "..###.......", "...##.......", "....#.......");
        sign(root, "swimming", blue,
            ".....##.....", "...##..#.##.", "..#...##.##.", "....####....",
            "..####......", "##..##..##..", "..##..##..##", ".~~..~~..~~.");
        sign(root, "slide", teal,
            ".####...oo..", ".#..##..oo..", ".##.#.##....", ".#..#..##...",
            ".##.#...###.", ".#..#.......", "##..##..##..", "..##..##..##");
        sign(root, "lifeguard", teal,
            "....++++....", "...#++++#...", "..##....##..", "..++....++..",
            "..++....++..", "..##....##..", "...#++++#...", "....++++....");
        sign(root, "no_diving", ivory,
            "...++++++...", "..++....++..", ".+..+**...+.", ".+.**+..**+.",
            ".+*...+.**+.", ".+.....++.+.", "..++....++..", "...++++++...");
        String[][] depths = {
            {".*.", "**.", ".*.", ".*.", "***"},
            {"***", "..*", "***", "*..", "***"},
            {"***", "..*", "***", "..*", "***"}
        };
        for (int i = 0; i < depths.length; i++) {
            String[] n = depths[i];
            sign(root, "depth_" + (i + 1), ivory,
                ".*.." + n[0] + ".......", "***." + n[1] + ".......", ".*.." + n[2] + ".*****.",
                ".*.." + n[3] + ".*.*.*.", "***." + n[4] + ".*.*.*.", ".*............",
                ".**..**..**...", "...**..**..**.");
        }
    }

    // Keep the same clear aperture on the front for the live race times.
    private static BufferedImage scoreboard(boolean front) {
        var panel = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                int color = front ? (y == 4 ? 0x204247 : 0x11292e) : 0x327378;
                if (!front && x % 2 == 0 && x > 2 && x < 13 && y >= 3 && y <= 6) color = 0x18373b;
                if (!front && y >= 8 && y <= 11 && x >= 4 && x <= 11)
                    color = y == 8 || y == 11 || x == 4 || x == 11 ? BRASS : 0x19373f;
                if (y == 1 || y == 12 || x == 1 || x == 14) color = SHADE;
                if (y == 0 || y == 13 || x == 0 || x == 15) color = y == 0 ? GLEAM : BRASS;
                if ((y == 1 || y == 12) && (x == 1 || x == 14)) color = GLEAM;
                panel.setRGB(x, y, color);
            }
        }
        return panel;
    }

    public static void main(String[] args) throws Exception {
        var atlas = new BufferedImage(4 * SIZE, 4 * SIZE, BufferedImage.TYPE_INT_ARGB);
        for (int mask = 0; mask < 16; mask++) {
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    atlas.setRGB(mask % 4 * SIZE + x, mask / 4 * SIZE + y, window(x, y, mask));
                }
            }
        }
        Path root = Path.of("src/main/resources/assets/create_waterparked/textures/block/pool");
        signs(root);
        ImageIO.write(scoreboard(true), "png", root.resolve("scoreboard/panel.png").toFile());
        ImageIO.write(scoreboard(false), "png", root.resolve("scoreboard/back.png").toFile());
        ImageIO.write(atlas, "png", root.resolve("terrace/window.png").toFile());
        ImageIO.write(pennants(), "png", root.resolve("entry/pennants.png").toFile());
    }
}

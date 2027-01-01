import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Run java assetgen/models/LaunchGaugeSprites.java from the project root. */
class LaunchGaugeSprites {
    private static final Path OUT = Path.of("src/main/resources/assets/create_waterparked/textures/gui/sprites/hud");
    private static final int LENGTH = 10 * 16, CAP = 11, WIDTH = LENGTH + 2 * CAP, HEIGHT = 7;
    private static final int INK = 0x281c1c, BRONZE = 0x78402c, COPPER = 0xb45c33;
    private static final int BRASS = 0xd78c42, GOLD = 0xffc76b, POLISH = 0xffedb3;
    private static final String[] FITTING = {
        "..#####.###",
        ".#GPPGB#PG#",
        "#PB###B#GB#",
        "#G#abc#CGB#",
        "#B#def#RBC#",
        ".#CRRRC#CR#",
        "..#####.###"
    };

    private enum Gauge {
        // Top shadow, reflected sky, middle, deep water, base, bevel, specular.
        FRAME(0x16242a, 0x425761, 0x273942, 0x263039, 0x111b24, 0x334c53, 0x697a78),
        WATER(0x166986, 0x8ff6ed, 0x28c7d5, 0x169ab8, 0x0d608a, 0x57e7ec, 0xecffec),
        READY(0xb75622, 0xfff8af, 0xffcf49, 0xf79d29, 0xc76323, 0xffde62, 0xffffe4);

        final int[] glass;
        Gauge(int... glass) { this.glass = glass; }
    }

    private static int fitting(char pixel, Gauge light) {
        return switch (pixel) {
            case '#' -> INK;
            case 'R' -> BRONZE;
            case 'C' -> COPPER;
            case 'B' -> BRASS;
            case 'G' -> GOLD;
            case 'P' -> POLISH;
            case 'a' -> light.glass[6];
            case 'b' -> light.glass[1];
            case 'c', 'e' -> light.glass[2];
            case 'd' -> light.glass[3];
            case 'f' -> light.glass[4];
            default -> throw new IllegalArgumentException("Unknown pixel " + pixel);
        };
    }

    private static int chamber(Gauge gauge, int x, int y) {
        int u = x % 16;
        // A dark metal rail and brass retaining clips keep the ten glass sections legible.
        if (y == 0 || y == HEIGHT - 1) return INK;
        if (u == 0 || u == 15) {
            if (x == 0 || x == LENGTH - 1) return gauge.glass[4];
            boolean middle = x == LENGTH / 2 || x == LENGTH / 2 - 1;
            return switch (y) {
                case 1 -> u == 0 ? BRASS : POLISH;
                case 2 -> u == 0 ? BRONZE : GOLD;
                case 3 -> middle ? BRASS : INK;
                case 4 -> u == 0 ? INK : COPPER;
                default -> u == 0 ? BRONZE : BRASS;
            };
        }
        if (y == 1) return u < 4 ? GOLD : u == 4 ? POLISH : BRASS;
        if (y == 5) return u < 3 ? COPPER : BRONZE;
        int v = y - 2;
        if (u + v == 6 || u + v == 7) return gauge.glass[v == 0 ? 6 : v == 1 ? 5 : 2];
        if (u == 1 || u == 14) return gauge.glass[v == 0 ? 2 : 4];
        return gauge.glass[y - 1];
    }

    private static BufferedImage sprite(Gauge state) {
        var image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < CAP; x++) {
                char pixel = FITTING[y].charAt(x);
                if (pixel == '.') continue;
                image.setRGB(x, y, 0xff000000 | fitting(pixel, state));
                Gauge outlet = state == Gauge.READY ? state : Gauge.FRAME;
                image.setRGB(WIDTH - 1 - x, y, 0xff000000 | fitting(pixel, outlet));
            }
            for (int x = 0; x < LENGTH; x++) {
                image.setRGB(CAP + x, y, 0xff000000 | chamber(state, x, y));
            }
        }
        // The HUD samples these last two columns at the advancing surface of the water.
        if (state == Gauge.WATER) {
            int[] edge = {0xfaffec, 0xc1fff6, 0x66dcec};
            for (int i = 0; i < 3; i++) {
                image.setRGB(CAP + LENGTH - 2, 2 + i, 0xff000000 | edge[i]);
                image.setRGB(CAP + LENGTH - 1, 2 + i, 0xff000000 | state.glass[i == 1 ? 1 : 3]);
            }
        }
        return image;
    }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(OUT);
        for (var state : Gauge.values()) {
            String file = "launch_" + state.name().toLowerCase(java.util.Locale.ROOT) + ".png";
            ImageIO.write(sprite(state), "png", OUT.resolve(file).toFile());
        }
    }
}

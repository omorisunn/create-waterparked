import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Run java assetgen/models/ItemSprites.java from the project root. One character is one texel. */
class ItemSprites {
    private static final Path OUT = Path.of("src/main/resources/assets/create_waterparked/textures/item");
    private static final int SIZE = 16;

    private static int color(char pixel, int[] cloth) {
        return switch (pixel) {
            case '#' -> 0x523128;
            case 'C' -> 0x995a3d;
            case 'G' -> 0xd3a155;
            case 'Y' -> 0xffd770;
            case 'P' -> 0xfff9c7;
            case 'N' -> 0x1f2b3b;
            case 'D' -> 0x236072;
            case 'T' -> 0x28939f;
            case 'A' -> 0x53d1cb;
            case 'I' -> 0xc6f5e9;
            case 'B' -> 0x8a3040;
            case 'R' -> 0xdb493e;
            case 'S' -> 0xff905c;
            case '1', '2', '3', '4' -> cloth[pixel - '1'];
            default -> throw new IllegalArgumentException("Unknown pixel " + pixel);
        };
    }

    private static void draw(String name, String... rows) throws IOException {
        draw(name, new int[0], rows);
    }

    private static void draw(String name, int[] cloth, String... rows) throws IOException {
        if (rows.length != SIZE) throw new IllegalArgumentException(name);
        var sprite = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < SIZE; y++) {
            if (rows[y].length() != SIZE) throw new IllegalArgumentException(name + " row " + y);
            for (int x = 0; x < SIZE; x++) {
                char pixel = rows[y].charAt(x);
                if (pixel != '.') sprite.setRGB(x, y, 0xff000000 | color(pixel, cloth));
            }
        }
        ImageIO.write(sprite, "png", OUT.resolve(name + ".png").toFile());
    }

    // All three fabrics hang from the same rod. The badge stays legible at one GUI pixel per texel.
    private static void curtain(String dye, int[] cloth, String... badge) throws IOException {
        draw(dye + "_changing_curtain", cloth,
            "................",
            "..###.###.###...",
            "#PYYPYYPYYPYYYG#",
            "#GCCC#CCC#CCCGC#",
            ".#432143214321#.",
            ".#PPYGPPYGPPYG#.",
            ".#4321NNNN4321#.",
            ".#432N" + badge[0] + "N321#.",
            ".#432N" + badge[1] + "N321#.",
            ".#432N" + badge[2] + "N321#.",
            ".#432N" + badge[3] + "N321#.",
            ".#4321NNNN4321#.",
            ".#432143214321#.",
            ".#PPYGPPYGPPYG#.",
            ".#321#321#321##.",
            "..###.###.###...");
    }

    public static void main(String[] args) throws IOException {
        Files.createDirectories(OUT);
        draw("brass_boat_hook",
            "..........####..",
            ".........#PYYG#.",
            "........#YP##YG#",
            "........#G#..#Y#",
            ".......##G#..#G#",
            ".......#Y#...#Y#",
            "......#PG#.#Y#G#",
            ".....NIGC#.#PGC#",
            "....NATDN...###.",
            "...NATDN........",
            "..NPGDN.........",
            ".NYGCN..........",
            "NIADN...........",
            "NATN............",
            "#YG#............",
            ".##.............");
        draw("brass_swim_hoop",
            "......####......",
            "....##PYYG##....",
            "...#YIAAAATG#...",
            "..#PIA####ATG#..",
            ".#YAG#....#ATG#.",
            ".#PG#......#AG#.",
            "#PY#........#YG#",
            "#YG#........#GG#",
            "#GC#........#GC#",
            "#YG#........#YG#",
            ".#YG#......#GC#.",
            ".#CYG#....#GYC#.",
            "..#CGG#NN#GGC#..",
            "...##DNSRND##...",
            "....#GNRBNG#....",
            ".....######.....");
        draw("waterpark_pass",
            "................",
            "................",
            "...........####.",
            ".......####PYYG#",
            "...####PYYGBSSB#",
            ".##PYYYTTTABPPB#",
            "#YYTAYAAAATBRR#.",
            "#GTAYPYAAIIBR#..",
            "#CTAAYAAIITBRB#.",
            ".#YAIIIITTTBPPB#",
            "#GAIITTTDDGRRRB#",
            "#GTTDDGYYGC####.",
            "#GGYYGC####.....",
            "#GC####.........",
            ".##.............",
            "................");
        curtain("red", new int[]{0x8a3040, 0xbe4741, 0xdb5741, 0xf58160},
            "RPPR", "PDDP", "PDDP", "RPPR");
        curtain("cyan", new int[]{0x0f5272, 0x1a8094, 0x289fae, 0x53d1cb},
            "AIII", "IATT", "TTAI", "IIIA");
        curtain("yellow", new int[]{0xab5529, 0xd38c2e, 0xe6a530, 0xf7cf56},
            "TYYT", "YPPY", "YPPY", "TYYT");
    }
}

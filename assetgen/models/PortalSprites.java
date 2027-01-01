import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Run java assetgen/models/PortalSprites.java from the repository root.
 * Each glyph occupies one texel. The turned 2x10 strips fit beside the bearing. */
class PortalSprites {
    private static final Path OUT = Path.of("src/main/resources/assets/create_waterparked/textures/block");
    private static final String KEYS = ".-:oO#bBYWagtT";
    private static final int[] COLORS = {
        0x201d24, 0x332d35, 0x494349, 0x625c5b, 0x847c72, 0xada597,
        0x6f4127, 0x996132, 0xc78941, 0xf1be65,
        0x184249, 0x277776, 0x52c6b0, 0x9bf4dc
    };

    private final BufferedImage tile = new BufferedImage(16,16,BufferedImage.TYPE_INT_RGB);
    private void paint(int x, int y, String... rows) {
        for (String row : rows) {
            for (int i=0;i<row.length();i++) tile.setRGB(x+i,y,COLORS[KEYS.indexOf(row.charAt(i))]);
            y++;
        }
    }

    private void make(String suffix, String above, String below, String... indicator) throws IOException {
        paint(0,0,
            "BWWWYWWWYB", "W"+above+"Y", "Ybo-::--bB", "YB-....-BB",
            "YB:....:bY", "Yb:....:BB", "YB-....-BB", "Ybo::::obB",
            "B"+below+"B", "bBBYYBBBBb");
        paint(10,0,
            "YBo-#o", "WY:.:.", "YB-.Oo", "YB-.Oo", "WB:.o:", "WB-.o:",
            "YB-.Oo", "YB-.Oo", "WY:.:.", "YBo-o:");
        paint(0,10,indicator);
        paint(8,10, ":-.----:", "o:--:--o", "O:----:o", "o:----:o", "o:-----:", ":oooooo:");
        ImageIO.write(tile,"png",OUT.resolve("portal_attachment"+suffix+".png").toFile());
    }

    public static void main(String[] args) throws IOException {
        PortalSprites s = new PortalSprites();
        s.make("", "B:o..o:B", "b:o..o:b",
            ":-....-:", "#o-..-#o", "Oo:..:Oo", "o:....o:", "o:----o:", ":oooooo:");
        s.make("_forward", "aTttTTga", "agttttga",
            "o:----:o", "BTt.gtaB", "Y.Tt.TtY", "Y.gt.gtY", "Btg.gt.B", "o:aaaa:o");
        s.make("_reverse", "bWWYbWYb", "bYWbYWYb",
            "o:----:o", ".YWW.-:o", "YWYY..:o", "o:..WWYB", "o:-.YYB.", "o:----:o");
    }
}

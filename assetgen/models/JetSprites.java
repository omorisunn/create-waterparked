import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Original, seamless two-block water texture. The faceted stream is tinted with
 * the biome colour at draw time. One texel spans 1/16 block along either axis. */
public final class JetSprites {
    private static final int[] WATER = { 0x965fc0ee, 0x9b78cff6, 0xab8bdaf9, 0xbaaceaff, 0xdddcfbff, 0xedf4ffff };
    private static final int SIZE = 32;
    private static void run(BufferedImage image, int x, int y, int h, int value) {
        for (int v = 0; v < h; v++)
            image.setRGB(x & 31, (y + v) & 31, WATER[value]);
    }
    // Four 16px frames. The centre stays broken up around the mouth of the jet.
    // The pale outer arcs travel outwards, breaking into individual droplets.
    private static BufferedImage foam() {
        BufferedImage image = new BufferedImage(SIZE,SIZE,BufferedImage.TYPE_INT_ARGB);
        for (int frame = 0; frame < 4; frame++) {
            final int u = (frame & 1) * 16, v = (frame >> 1) * 16;
            for (int y = 1; y < 15; y++) for (int x = 1; x < 15; x++) {
                double a = x - 7.5, b = y - 7.5, r = Math.hypot(a,b);
                double angle = Math.atan2(b,a);
                int sector = (int)Math.floor((angle+Math.PI) * (16/Math.PI));
                int noise = (sector*17 + sector*sector*3 + 5) & 15;
                int flicker = ((x*53 + y*31 + frame*5 + x*y*11) & 15);
                int color = 0;
                double d = r - (3.25 + frame*.87 + noise*.067);
                if (Math.abs(d) < .6 && noise > frame*2)
                    color = ((201-35*frame)<<24) | 0xdbffff;
                else if (d > .6 && d < 1.75 && flicker < 2)
                    color = 0x97eeffff;
                if (r > .85 && r < 2.55+Math.sin(4*angle+frame)*.56 && flicker >= 3)
                    color = flicker < 9 ? 0x90a7e5f8 : 0xd9efffff;
                if (color != 0) image.setRGB(u+x,v+y,color);
            }
        }
        return image;
    }
    // Four 32 x 8 swirls. The mesh samples just the middle 18/22/27/32
    // columns for each pool size, keeping the foam at 16 texels per block.
    private static BufferedImage whirlpool() {
        BufferedImage image = new BufferedImage(SIZE,SIZE,BufferedImage.TYPE_INT_ARGB);
        for (int row = 0; row < 4; row++) {
            for (int x = 1; x < 31; x++) {
                int noise = (x*17 + x*x*5 + row*7 + x*row*3) & 31;
                int y = 8*row + 3 + ((x + 5*row) / 8 & 1);
                if (x >= 4 + row && x <= 27 - row && noise != 0)
                    image.setRGB(x,y,noise < 7 ? 0xb196e2fc : 0xeafdffff);
                if (x > 10 && x < 22 && noise > 5)
                    image.setRGB(x,y+1,0x94bbf6ff);
                if (noise < 6 || noise > 28)
                    image.setRGB(x,y + (noise < 6 ? -2 : 2),0xbfe5ffff);
            }
        }
        return image;
    }

    public static void main(String[] args) throws IOException {
        Path root = args.length == 0 ? Path.of("src/main/resources/assets/create_waterparked/textures/block") : Path.of(args[0]);
        Files.createDirectories(root);
        BufferedImage image = new BufferedImage(SIZE,SIZE,BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < SIZE; x++) {
            int row = (x*17+x*x*3) & 31;
            run(image,x,0,SIZE,1);
            run(image,x,row,12,2);
            run(image,x,row+18,7,0);
            run(image,x,row+4,4,3);
            run(image,x,row+6,1,4);
        }
        for (int i = 0; i < SIZE; i+=4) {
            int row = 7*i + i/2;
            run(image,i,row,15,3);
            run(image,i,row+1,8,4);
            run(image,i,row+9,3,5);
            run(image,i+1,row+10,6,3);
            run(image,i+2,row+19,2,4);
            run(image,i+3,row-4,11,0);
        }
        ImageIO.write(image,"png",root.resolve("park_jet.png").toFile());
        ImageIO.write(foam(),"png",root.resolve("park_foam.png").toFile());
        ImageIO.write(whirlpool(),"png",root.resolve("park_whirlpool.png").toFile());
    }
}

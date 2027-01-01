import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** From the project root, run java assetgen/models/RefillSprites.java.
 * The nozzle atlas uses texels, independent of Minecraft's normalized UVs. */
class RefillSprites {
    static final Path OUT = Path.of("src/main/resources/assets/create_waterparked/textures/block");
    static final int[] COPPER = {0x62342d,0x8a4734,0xae5a40,0xcc7150,0xe88a60,0xffb181};
    static final int[] BRASS = {0x815126,0xa96a31,0xca8f3a,0xe7b84e,0xf5d56f,0xffed9f};
    static final int[] IRON = {0x292226,0x363137,0x49444a,0x5d5858,0x736d68,0x918678};
    static final int[] WATER = {0x101e2c,0x1a3746,0x205363,0x258099,0x50bdd0,0x97e6e0};

    private final BufferedImage image;
    RefillSprites(int size) { image = new BufferedImage(size,size,BufferedImage.TYPE_INT_RGB); }
    void pixel(int x,int y,int color) { image.setRGB(x,y,color); }
    void paint(int x,int y,int w,int h,int[] shades,int index) {
        for (int j=y;j<y+h;j++) for (int i=x;i<x+w;i++) {
            int fleck = (i*213+j*107+(i>>1)*7+j*i*3)&31;
            pixel(i,j,shades[Math.clamp(index+(fleck<4?-1:fleck>28?1:0),0,5)]);
        }
    }
    void plate(int x,int y,int w,int h,int[] shades) {
        paint(x,y,w,h,shades,3);
        paint(x,y,1,h,shades,4);
        paint(x,y,w-1,1,shades,5);
        paint(x+w-1,y,1,h,shades,2);
        paint(x,y+h-1,w,1,shades,1);
        pixel(x+w-1,y+h-1,shades[0]);
    }
    void port(int x,int y,int size) {
        plate(x,y,size,size,BRASS);
        int rim=size>=8?2:1;
        int s=size-2*rim;
        paint(x+rim,y+rim,s,s,WATER,1);
        paint(x+rim,y+size-rim-1,s,1,WATER,3);
        if(size>=8) {
            paint(x+1,y+1,1,size-2,BRASS,3);
            paint(x+rim,y+rim,s,1,WATER,0);
            pixel(x+rim,y+size-rim-1,WATER[5]);
            pixel(x+size-2,y+1,BRASS[5]);
        }
    }
    void save(String name) throws IOException {
        Path path=OUT.resolve(name+".png");
        Files.createDirectories(path.getParent());
        ImageIO.write(image,"png",path.toFile());
    }
    static void housing(String size,int marks) throws IOException {
        var m=new RefillSprites(16);
        m.paint(0,0,16,16,COPPER,3);
        m.plate(0,0,10,10,IRON);
        m.plate(1,1,8,8,COPPER);
        m.plate(2,2,6,6,BRASS);
        m.paint(3,3,4,4,WATER,1);
        m.paint(3,6,4,1,WATER,3);
        m.pixel(3,6,WATER[5]);
        m.paint(0,10,10,2,IRON,2);
        m.paint(0,12,10,3,COPPER,3);
        m.paint(0,15,10,1,COPPER,5);
        for(int x=0;x<marks;x++) {
            m.paint(5-marks+x*2,12,1,3,BRASS,4);
            m.pixel(5-marks+x*2,12,BRASS[5]);
        }
        // A strip dedicated to the tube skin.
        m.paint(10,0,6,16,IRON,2);
        m.paint(12,0,1,16,IRON,3);
        for(int y : new int[]{0,8}) {
            m.paint(10,y,6,1,COPPER,4);
            m.paint(10,y+1,6,1,COPPER,2);
        }
        m.save("slide_refill_"+size+"_attachment");
    }
    public static void main(String[] args) throws IOException {
        housing("micro",1);
        housing("medium",2);
        housing("large",3);
        housing("jumbo",5);
        var n=new RefillSprites(32);
        n.paint(0,0,32,32,IRON,1);
        n.plate(0,0,16,16,COPPER);
        n.plate(16,0,16,16,IRON);
        n.port(0,16,4);
        n.port(4,16,8);
        n.plate(12,16,8,4,BRASS);
        n.plate(20,16,4,2,BRASS);
        n.plate(0,24,16,4,COPPER);
        n.paint(0,28,16,4,IRON,2);
        n.paint(0,28,16,1,IRON,4);
        n.plate(16,24,16,4,IRON);
        n.paint(16,28,16,4,COPPER,2);
        n.paint(16,28,16,1,COPPER,5);
        n.plate(24,16,8,8,COPPER);
        n.save("slide_refill/manifold");
    }
}

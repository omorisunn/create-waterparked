import java.nio.file.Path;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

/** The rope, the split mural and the small position lights share the block's 16px scale. */
class QueueSprites {
    static final Path ROOT = Path.of("src/main/resources/assets/create_waterparked/textures/block/pool/queue");

    static void sprite(String name, BufferedImage img) throws Exception {
        ImageIO.write(img, "png", ROOT.resolve(name+".png").toFile());
    }

    static void weave(String name, int dark, int fabric, int highlight) throws Exception {
        var t = new BufferedImage(16,16,BufferedImage.TYPE_INT_RGB);
        for (int y=0; y<16; y++)
            for (int x=0; x<16; x++) {
                int v = (x+y)%8;
                int c = v==0||v==3||v==6 ? highlight : v==2||v==7 ? dark : fabric;
                t.setRGB(x,y,c);
            }
        sprite(name,t);
    }
    public static void main(String[] args) throws Exception {
        ROOT.toFile().mkdirs();
        weave("red",0x802b29,0xb64236,0xd95d47);
        weave("cyan",0x205058,0x2f8182,0x44afb0);
        weave("yellow",0xa66d27,0xd99b31,0xf5d35c);

        var pole=new BufferedImage(16,16,BufferedImage.TYPE_INT_RGB);
        int[] bronze={0x4f3528,0xb57943,0x794733,0x30272a,0x30272a,0x453228,0x744a2f,0x9c6545,0x774d34,0x4b3024};
        for(int y=0;y<16;y++)for(int x=0;x<10;x++){
            int c=bronze[x];
            boolean edge=x==0||x==5||x==9;
            if(y==1||y==11||y==12||y==15)c=edge?0x262426:0x403e41;
            if(y==2||y==10)c=edge?0x4c483f:0xe3b660;
            if(y==0)c=edge?0x262426:0x545455;
            pole.setRGB(x,y,c);
        }
        int[] blueSteel={0x3c393b,0x666d6c,0xa5afa8,0x5a625f};
        for(int y=1;y<14;y++)for(int x=0;x<4;x++){
            int c=blueSteel[x];
            if(y==1||y==2||y==4||y==12)c=x==0?0x5c3b27:0xc9954d;
            if(y==3||y==7||y==13)c=x==0?0x2a2727:0x464543;
            pole.setRGB(x+11,y,c);
        }
        sprite("post",pole);

        var flag = new BufferedImage(16,16,BufferedImage.TYPE_INT_RGB);
        String[] pattern = {
            "################",
            "#..oo......oo..#",
            "#......oo......#",
            "#.oo..oOOo..oo.#",
            "#....oOOOOo....#",
            "#~~..oooooo..~~#",
            "#..~~..~~..~~..#",
            "#..==~~==~~==..#",
            "################"
        };
        for (int y=0; y<pattern.length; y++) for (int x=0; x<16; x++)
            flag.setRGB(x,y,switch(pattern[y].charAt(x)) {
                case '#' -> 0x143942;
                case 'o' -> 0xd7a050;
                case 'O' -> 0xfadd81;
                case '~' -> 0xbee7cc;
                case '=' -> 0x429896;
                default -> 0x285b62;
            });
        sprite("sunrise",flag);

        var t = new BufferedImage(16,16,BufferedImage.TYPE_INT_RGB);
        for(int y=0; y<16; y++)for(int x=0; x<16; x++)t.setRGB(x,y,0x302c2b);
        int[] colors={0xc85239,0x50bc83,0xf0a33c,0x68b4d7};
        int[] bright={0xff8966,0x9ce6a3,0xffd474,0xa8e3ee};
        // Red bar, green arrow, amber hourglass, blue override. Shapes remain legible without hue.
        String[][] symbols={{"...","+++","..."},{".+.","..+",".+."},{"+++",".+.","+++"},{"..+","++.", "+.."}};
        for(int k=0;k<4;k++)for(int y=0;y<3;y++)for(int x=0;x<3;x++)
            if(symbols[k][y].charAt(x)=='+')t.setRGB(4*k+x, y+12, x==1||y==0?bright[k]:colors[k]);
        for(int y=0;y<4;y++)for(int x=0;x<4;x++){
            int c=(x==1||x==2||y==1||y==2)?0xe4b763:0x724731;
            t.setRGB(4+x,8+y,c);
            t.setRGB(8+x,8+y,(y==1||y==2)?0xe4b763:0x724731);
        }
        sprite("signals", t);
    }
}

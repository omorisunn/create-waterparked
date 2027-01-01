import java.awt.image.BufferedImage;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Original marked enamel surfaces. A sprite pixel is one sixteenth of a block. */
class InstrumentSprites {
    static final Path TARGET = Path.of("src/main/resources/assets/create_waterparked/textures/block/instrument");

    static BufferedImage blank(int base) {
        var image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
        rect(image, 0, 0, 16, 16, base);
        return image;
    }

    static void rect(BufferedImage image, int x, int y, int w, int h, int color) {
        for (int v = y; v < y + h; v++)
            for (int u = x; u < x + w; u++)
                image.setRGB(u, v, color);
    }

    static void save(BufferedImage image, String id) throws Exception {
        ImageIO.write(image, "png", TARGET.resolve(id + ".png").toFile());
    }

    static void marked(BufferedImage image, int x, int y, String... rows) {
        for (int v = 0; v < rows.length; v++)
            for (int u = 0; u < rows[v].length(); u++) {
                int col = switch (rows[v].charAt(u)) {
                    case 'k' -> 0x302c2b;
                    case 'f' -> 0x51473e;
                    case 'w' -> 0xeee5c3;
                    case 's' -> 0xcabf9d;
                    case 'R' -> 0xbe3a2d;
                    case 'G' -> 0x57955c;
                    case 'Y' -> 0xdb9a39;
                    case 'g' -> 0x53786f;
                    case 'b' -> 0x47828a;
                    case 'B' -> 0x91cfca;
                    case 'u' -> 0xe8e2c1;
                    default -> -1;
                };
                if (col >= 0) image.setRGB(x + u, y + v, col);
            }
    }

    private static void slot(boolean lit,String suffix) throws Exception {
        var t=blank(0x262427);
        rect(t,2,2,12,3,0x583c24);
        rect(t,3,2,10,1,0x735132);
        rect(t,3,3,10,1,0x66462c);
        rect(t,3,5,10,1,0xd9a960);
        rect(t,3,10,10,1,0x976040);
        rect(t,3,11,10,3,0x503121);
        rect(t,4,11,8,1,0x714c2d);
        rect(t,6,12,4,2,0x2a2121);
        rect(t,7,12,2,1,lit?0xffb74a:0x9e4333);
        rect(t,0,6,1,4,0x55555a);
        save(t,"passage_divider"+suffix);
    }
    private static void clock(boolean lit,String suffix) throws Exception {
        int signal=lit?0xff7743:0x902a2b;
        var t=blank(0x292528);
        rect(t,1,0,2,2,signal);
        rect(t,1,0,2,1,lit?0xffcf93:0xc54531);
        rect(t,2,6,12,1,0x817787);
        rect(t,2,7,12,1,0x55505c);
        rect(t,2,12,12,1,0x46444a);
        for(int i=0;i<4;i++){
            rect(t,4+i*2,9,1,2,lit?0xf1c06a:0x795340);
            rect(t,4+i*2,10,1,1,lit?0xffda84:0xb2824e);
        }
        save(t,"dispatch_timer"+suffix);
    }
    private static void relay() throws Exception {
        var t=blank(0x39333f);
        rect(t,2,2,12,12,0x82798f);
        rect(t,3,3,10,10,0x655e73);
        rect(t,3,4,10,1,0x44404b);
        rect(t,3,11,10,1,0x44404b);
        rect(t,7,2,2,12,0x752f34);
        rect(t,5,5,6,6,0x25232a);
        marked(t,6,6,"fffff","kuYuk","kfYfk","kuYuk","fffff");
        rect(t,8,7,1,1,0xffbe6b);
        rect(t,8,9,1,1,0xffbe6b);
        save(t,"relay");
    }

    private static void bell() throws Exception {
        var t=blank(0x724631);
        String[] rows={"01345532","02455532","02455432","02445432","02334432","01223221",
                       "0122333321","1233444432","0122222221","1234544432"};
        int[] gold={0x55372a,0x754830,0xa3693d,0xcb914a,0xe8b965,0xf6d884};
        for(int i=0;i<rows.length;i++){
            var line=rows[i];
            for(int j=0;j<line.length();j++)t.setRGB((16-line.length())/2+j,i+4,gold[line.charAt(j)-'0']);
        }
        save(t,"bell_metal");
    }

    private static void casing() throws Exception {
        var oak = blank(0x292527);
        var plate = blank(0x27272b);
        var socket = blank(0x262427);
        int[] polished = {0x25252a,0x404240,0x626562,0x8d948e,0xb1b9b1,0xc6ccc2};
        int[] wood = {0x211b19,0x33241b,0x503421,0x67482c,0x785837,0x896640};
        // Dark rim and bevels baked into the 12-pixel face. The only protrusions are working parts.
        for(int y=0;y<12;y++)for(int x=0;x<12;x++){
            int depth = Math.min(Math.min(x,y),Math.min(11-x,11-y));
            int top = (x < 6 && x <= y || y < 6 && y <= x) ? 1 : 0;
            int grain = (x*7+y*17+x*y*3)%13;
            int zinc = depth==0 ? 1 : depth==1 ? 2+top+((x+y)%3==0?1:0) :
                       depth==2 ? 4+top : grain<3?4:3;
            if ((x==1||x==10)&&(y==1||y==10)) zinc=1;
            int board = x==0 || y==0 || x==11 || y==11 ? 0 :
                        x==1||x==10||y==1||y==10 ? 1+top :
                        x==5||x==8 ? 1 : 2 + (x%3==0?1:0)+(grain<4?1:0);
            oak.setRGB(x+2,y+2,wood[board]);
            plate.setRGB(x+2,y+2,polished[zinc]);
            int p = depth<2 ? polished[zinc] : wood[board];
            if(depth==2) p=polished[0];
            if(depth==3) p=polished[2+top+grain%2];
            if(depth>=4) p=polished[0];
            socket.setRGB(x+2,y+2,p);
        }
        save(oak,"cap");
        save(plate,"plate");
        save(socket,"socket");
    }

    public static void main(String[] args) throws Exception {
        TARGET.toFile().mkdirs();
        casing();
        bell();
        var trim = blank(0x373538);
        rect(trim,0,0,1,9,0xc54a33);
        rect(trim,0,3,1,4,0xd96643);
        rect(trim,1,0,4,10,0x9c3023);
        rect(trim,8,2,4,12,0x9c815e);
        save(trim,"trim");
        var drum=blank(0x423b39);
        int[] iron={0x302c2e,0x646460,0x929891,0xc4c7bd};
        for(int j=0;j<8;j++)for(int i=0;i<6;i++){
            int color=i==0||i==5 ? (j==0||j==7?0x945e38:j==2?0xffe398:0xe1a958) :
                      iron[j==0||j==7?0:i==1||i==4?1:j==2||j==3?3:2];
            drum.setRGB(5+i,4+j,color);
        }
        save(drum,"brake_drum");
        relay();

        var wheels = blank(0x292829);
        String[] digits = {"uuu/u.u/u.u/uuu",".u./uu./.u./uuu","uuu/..u/uu./uuu","uuu/.uu/..u/uuu","u.u/u.u/uuu/..u",
                           "uuu/uu./..u/uuu","u../uuu/u.u/uuu","uuu/..u/.u./.u.","uuu/uuu/u.u/uuu","uuu/u.u/uuu/..u"};
        for (int i=0; i<digits.length; i++)
            marked(wheels, 4*(i%4),5*(i/4),digits[i].split("/"));
        save(wheels, "digits");
        for (boolean lit : new boolean[]{false,true}) {
            String suffix = lit ? "_on" : "";
            var dial = blank(0x39373a);
            rect(dial, 0,0,4,4,lit ? 0xf67643 : 0x692b25);
            rect(dial, 1,1,2,2,lit ? 0xffd696 : 0xa44531);
            marked(dial,3,3,
                "kkkkkkkkkk",
                "kfGGYYRRfk",
                "kGwwfwwwRk",
                "kwwwwwwwwk",
                "kfwwwwwwfk",
                "kswwsswwsk",
                "kssssssssk",
                "kffssssffk",
                "kffkkkkffk",
                "kkkkkkkkkk");
            rect(dial,6,10,4,1,lit ? 0xf46634 : 0x684435);
            save(dial,"slide_speedometer"+suffix);
            var hammer=blank(0x423d39);
            rect(hammer,1,3,2,3,lit?0xf78642:0x9c502b);
            rect(hammer,1,2,2,1,lit?0xffd15c:0xcd8a41);
            rect(hammer,1,13,14,1,0x8d948e);
            rect(hammer,1,14,14,1,0x575956);
            rect(hammer,4,13,8,1,0x765636);
            rect(hammer,4,14,8,1,0x4b3020);
            save(hammer,"slide_bell"+suffix);
            var shoes=blank(0x292527);
            rect(shoes,0,2,3,12,0x423b38);
            rect(shoes,1,3,1,9,0x755431);
            rect(shoes,0,4,3,2,0x775134);
            rect(shoes,0,10,3,2,0x755431);
            rect(shoes,0,6,3,4,0x281c1c);
            rect(shoes,1,7,1,2,lit?0xffbd64:0xc95734);
            rect(shoes,2,15,12,1,0x787e7b);
            rect(shoes,6,15,4,1,0xb04b31);
            save(shoes,"slide_brake"+suffix);
            slot(lit,suffix);
            clock(lit,suffix);
            var lens=blank(0x292629);
            int[] plank={0x362421,0x53331f,0x73502e,0x8c693e};
            for(int y=2;y<14;y++)for(int x=2;x<14;x++){
                int stripe=(x+y*3+x*y)%7;
                int c=(y==2||y==13||x==2||x==13)?0x302425:
                        y==3||y==12?0x805039:plank[x%3==1?0:stripe<3?2:1];
                lens.setRGB(x,y,c);
            }
            rect(lens,2,4,12,7,0x2a2424);
            rect(lens,2,5,12,5,0x8f5e41);
            rect(lens,3,5,10,5,0x29282a);
            rect(lens,3,4,10,1,0xaf6c44);
            rect(lens,3,10,10,1,0x6b4334);
            for(int left:new int[]{4,9}){
                rect(lens,left,6,3,3,lit?0x46845e:0x23505c);
                rect(lens,left+1,6,2,2,lit?0x82dc9a:0x398594);
                rect(lens,left+2,6,1,1,lit?0xc5fede:0x9ad7cd);
            }
            rect(lens,6,11,4,2,0x392420);
            rect(lens,7,11,2,1,lit?0xffb45e:0xac5439);
            save(lens,"raft_detector"+suffix);
        }
    }
}

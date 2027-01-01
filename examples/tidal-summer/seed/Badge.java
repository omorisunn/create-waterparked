import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** The little 64px world badge. Render once from this directory with Java 21. */
public final class Badge {
    static final BufferedImage pixels = new BufferedImage(64,64, BufferedImage.TYPE_INT_RGB);
    static final Graphics2D g = pixels.createGraphics();
    static void ink(int c){g.setColor(new Color(c));}
    static void box(int c,int x,int y,int w,int h){ink(c);g.fillRect(x,y,w,h);}
    static void disk(int c,int x,int y,int r){ink(c);g.fillOval(x-r,y-r,2*r,2*r);}
    static void pole(int x,int y,int h){box(0x065562,x-2,y,5,h);box(0xffe396,x-1,y,2,h-1);box(0xeb9539,x+1,y,1,h-1);}
    static void tube(Path2D path,int w,int dy,int tone){
        g.translate(0,dy);
        g.setStroke(new BasicStroke(w,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
        ink(tone);g.draw(path);g.translate(0,-dy);
    }
    public static void main(String... args)throws Exception{
        int[] sky={0x165a7a,0x137895,0x1293ab,0x0cb1bf,0x5bd0cf,0x9cdfcf,0xffdf98};
        for(int i=0;i<7;i++)box(sky[i],0,i*7,64,7);
        disk(0x26adba,46,18,15);
        disk(0xf3ab4c,46,18,14);
        disk(0xffdf73,46,18,13);
        disk(0xfff2b0,46,18,10);
        int shell=0xfff3d2;
        for(int[] d:new int[][]{{2,5,9},{8,8,12},{50,21,11},{55,23,9},{27,29,6},{3,26,7}})box(shell,d[0],d[1],d[2],1);
        // Twin golden rails above the surf.
        int dark=0x123749;
        for(int i=0;i<4;i++){
            int x=11+i*11;pole(x,16+i*9,33-i*8);
        }
        for(int i=0;i<6;i++){
            box(0x176477,4,17+4*i,7,2);
            box(0xffc653,4,17+4*i,7,1);
        }
        pole(3,13,32);
        Path2D.Double slide=new Path2D.Double();
        slide.moveTo(10,14);
        slide.curveTo(29,13,23,29,39,31);
        slide.curveTo(53,32,52,42,60,43);
        tube(slide,15,2,dark);tube(slide,13,2,0x9d3137);
        tube(slide,11,0,0xe94a37);tube(slide,7,-1,0xff773e);tube(slide,4,-2,0xffd373);
        tube(slide,2,-2,shell);
        box(dark,11,8,2,16);box(0xeeb345,12,8,1,14);
        box(dark,33,22,2,16);box(0xf8d981,34,23,1,14);
        box(dark,0,46,64,18);
        for(int i=0;i<64;i++){
            int y=(int)Math.round(47+2.3*Math.cos(i*.27));
            box(shell,i,y-1,1,4);box(0x7df2dc,i,y+2,1,4);
            box(0x0db0bc,i,y+5,1,5);box(0x097898,i,y+9,1,6);box(0x125877,i,y+14,1,7);
        }
        // Breaking curl in front of the flume.
        Path2D.Double wave=new Path2D.Double();
        wave.moveTo(-3,53);wave.curveTo(13,54,6,34,25,34);
        wave.curveTo(33,34,35,37,36,41);
        wave.curveTo(28,37,20,49,31,55);
        wave.curveTo(37,59,46,54,48,53);
        tube(wave,5,0,dark);tube(wave,3,0,shell);ink(0x1ec6c9);
        g.fill(wave);g.setClip(wave);
        disk(0x1192b0,22,57,18);disk(0x067091,22,57,14);
        disk(0xc6ffe1,29,42,7);disk(0x1ec6c9,28,44,6);
        g.setClip(null);
        for(int[] d:new int[][]{{8,42,2},{15,32,2},{19,30,1},{45,49,2},{53,57,3},{5,59,4},{40,59,2},{61,37,2}})box(shell,d[0],d[1],d[2],Math.min(2,d[2]));
        g.dispose();
        ImageIO.write(pixels,"png",new File("icon.png"));
    }
}

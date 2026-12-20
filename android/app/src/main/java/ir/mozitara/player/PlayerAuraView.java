package ir.mozitara.player;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

/** Animated ambient light field behind the immersive player. */
public final class PlayerAuraView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int accent = 0xFFF3123F;
    private int mode;
    private boolean playing;
    private long started = System.currentTimeMillis();

    public PlayerAuraView(Context c, AttributeSet a) { super(c, a); setLayerType(View.LAYER_TYPE_SOFTWARE, null); }
    public void setAccent(int color) { accent = color; invalidate(); }
    public void setMode(int value) { mode = value; invalidate(); }
    public void setPlaying(boolean value) { playing = value; invalidate(); }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w=getWidth(), h=getHeight();
        if (w<=0 || h<=0) return;
        float t=(System.currentTimeMillis()-started)/1000f;
        float pulse=playing ? (float)(0.5+0.5*Math.sin(t*1.35)) : 0.22f;
        int a=(int)(playing ? 48+38*pulse : 24);
        float cx=w*0.5f, cy=h*(mode==3?0.34f:0.29f);
        p.setShader(new RadialGradient(cx,cy,Math.max(w,h)*0.72f,
                new int[]{(accent & 0x00FFFFFF) | (a<<24), 0x0008080A}, null, Shader.TileMode.CLAMP));
        c.drawRect(0,0,w,h,p);
        p.setShader(null);
        p.setColor((accent & 0x00FFFFFF) | ((int)(playing?34+22*pulse:12)<<24));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.2f);
        float spread=playing? (float)(12*Math.sin(t*1.1)):0;
        for(int i=0;i<4;i++){
            float r=w*(0.24f+i*0.115f)+spread;
            c.drawCircle(cx,cy,r,p);
        }
        p.setStyle(Paint.Style.FILL);
        if(playing){
            for(int i=0;i<22;i++){
                float phase=t*(0.16f+(i%5)*0.035f)+i*2.399f;
                float x=cx+(float)Math.cos(phase)*w*(0.18f+(i%4)*0.055f);
                float y=cy+(float)Math.sin(phase*0.8f)*h*0.17f;
                p.setColor((accent&0x00FFFFFF)|((int)(24+30*(0.5+0.5*Math.sin(phase)))<<24));
                c.drawCircle(x,y,1.4f+(i%3)*0.7f,p);
            }
            postInvalidateDelayed(42);
        }
    }
}
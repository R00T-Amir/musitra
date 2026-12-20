package ir.mozitara.player;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

/** Premium spectrum / waveform renderer with mirrored bars and soft color falloff. */
public class VisualizerView extends View {
    private byte[] wave;
    private boolean spectrum;
    private int accent=0xFFF3123F;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow=new Paint(Paint.ANTI_ALIAS_FLAG);

    public VisualizerView(Context c, AttributeSet a){super(c,a);setLayerType(View.LAYER_TYPE_SOFTWARE,null);}
    public void setWave(byte[] w){wave=w;spectrum=false;postInvalidate();}
    public void setSpectrum(byte[] fft){wave=fft;spectrum=true;postInvalidate();}
    public void setColor(int color){accent=color;invalidate();}

    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        int w=getWidth(),h=getHeight();
        if(w<=0||h<=0)return;
        float mid=h*0.52f;
        paint.setShader(new LinearGradient(0,0,0,h,new int[]{0xFFF8F5F7,accent,0xFF650B20},null,Shader.TileMode.CLAMP));
        glow.setColor(accent);glow.setAlpha(44);glow.setShadowLayer(13,0,0,accent);
        if(wave==null||wave.length==0){
            int bars=54;float slot=w/(float)bars;
            for(int i=0;i<bars;i++){
                float envelope=(float)(0.18+0.82*Math.abs(Math.sin(i*0.31)+Math.cos(i*0.17))*0.5);
                float ht=(h*0.38f)*envelope;
                float left=i*slot+slot*0.22f;
                RectF r=new RectF(left,mid-ht,left+slot*0.55f,mid+ht*0.62f);
                c.drawRoundRect(r,slot*0.28f,slot*0.28f,glow);
                c.drawRoundRect(r,slot*0.28f,slot*0.28f,paint);
            }
            paint.setShader(null);return;
        }
        if(spectrum){
            int bins=Math.min(64,Math.max(1,wave.length/2));
            float slot=w/(float)bins;
            for(int i=0;i<bins;i++){
                int at=Math.min(wave.length-1,2+i*2);
                float raw=Math.abs(wave[at]);
                float mag=Math.min(1f,(float)Math.log1p(raw*raw)/5.2f);
                float ht=Math.max(3f,mag*(h*0.82f));
                float left=i*slot+slot*0.12f;
                RectF r=new RectF(left,mid-ht*0.62f,left+slot*0.72f,mid+ht*0.38f);
                c.drawRoundRect(r,slot*0.35f,slot*0.35f,glow);
                c.drawRoundRect(r,slot*0.35f,slot*0.35f,paint);
            }
        }else{
            Path p=new Path();int samples=wave.length;
            for(int x=0;x<w;x++){
                int i=Math.min(samples-1,(int)((x/(float)Math.max(1,w-1))*(samples-1)));
                float v=wave[i]/128f;float y=mid-v*(h*0.43f);
                if(x==0)p.moveTo(x,y);else p.lineTo(x,y);
            }
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2.2f);
            glow.setStyle(Paint.Style.STROKE);glow.setStrokeWidth(7f);
            c.drawPath(p,glow);c.drawPath(p,paint);
            paint.setStyle(Paint.Style.FILL);glow.setStyle(Paint.Style.FILL);
        }
        paint.setShader(null);
    }
}
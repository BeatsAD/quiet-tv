package home.quiet.tv;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ReplacementSpan;

/** Inline selection mark aligned with the label baseline. */
final class SettingsSelectionMark {
    private SettingsSelectionMark(){}
    static CharSequence label(String text,boolean selected,float unit){
        if(!selected)return text;
        SpannableString label=new SpannableString(text+"\ufffc");
        QuickControlIcon mark=new QuickControlIcon("check");int size=Math.round(10.56f*unit),gap=Math.round(4.8f*unit);mark.setBounds(0,0,size,size);
        label.setSpan(new ReplacementSpan(){
            @Override public int getSize(Paint paint,CharSequence text,int start,int end,Paint.FontMetricsInt metrics){return gap+size;}
            @Override public void draw(Canvas canvas,CharSequence text,int start,int end,float x,int top,int baseline,int bottom,Paint paint){
                Paint.FontMetricsInt metrics=paint.getFontMetricsInt();mark.color(paint.getColor());int save=canvas.save();
                canvas.translate(x+gap,baseline+(metrics.ascent+metrics.descent-size)/2f);mark.draw(canvas);canvas.restoreToCount(save);
            }
        },text.length(),label.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return label;
    }
}

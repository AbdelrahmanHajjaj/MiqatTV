package tv.miqat.companion;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import org.json.JSONObject;
import tv.miqat.core.DisplayText;
import tv.miqat.core.ThemeDocument;
import tv.miqat.core.ThemePalette;
import java.util.Map;

/** Small illustrative Home, not the TV renderer or a calculated prayer schedule. */
final class HomePreview extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arch=new Path();
    private static final String[] TIMES_24={"05:10","12:00","15:15","17:30","19:00"};
    private static final String[] TIMES_12={"5:10","12:00","3:15","5:30","7:00"};
    private final Map<String,String> values;
    private final JSONObject base, colors;
    private final boolean ar;
    private final boolean twelveHour, sideDial, signatureScene;
    private final tv.miqat.ui.SignaturePreview signature;

    HomePreview(Context context,Catalog catalog,Map<String,String> values,boolean ar,LanTv tv,boolean lg) {
        super(context);this.values=values;
        String systemLanguage=tv==null?catalog.data.optString("demoSystemLanguage"):tv.systemLanguage;
        twelveHour=DisplayText.INSTANCE.previewTwelveHourClock(values.get("display.clock"),tv==null?null:tv.systemClock);
        String language=values.get("display.language");
        this.ar="ar".equals(language)||"system".equals(language)&&systemLanguage.equals("ar");
        base=catalog.data.optJSONObject("colors");
        String id=values.get("appearance.theme");
        if("custom".equals(id)) {
            String saved=values.get("appearance.custom-theme");
            ThemeDocument draft=saved==null?null:ThemeDocument.Companion.parse(saved,ThemePalette.INSTANCE.importLimit(),
                    ThemeDocument.IntegerPolicy.EXACT_VALUE,true);
            colors=tv!=null && tv.customPalette!=null?tv.customPalette:
                    draft!=null && draft.getColors()!=null?new JSONObject(draft.getColors()):base;
        } else {
            JSONObject theme=catalog.data.optJSONObject("themes").optJSONObject(id);
            colors=theme==null?base:theme.optJSONObject("colors");
        }
        String scene = values.getOrDefault("appearance.background", "miqat_signature");
        signatureScene = ("miqat_signature".equals(scene) || "theme".equals(scene) && "mihrab".equals(id))
                && !"custom".equals(id);
        boolean full = "mihrab".equals(values.get("appearance.countdown"));
        boolean standardSize = Integer.parseInt(values.getOrDefault("display.size", "100")) <= 110;
        boolean centered = standardSize && (!full || signatureScene && "auto".equals(values.get("appearance.position")))
                && !"classic".equals(values.get("appearance.favourites"));
        sideDial = full && signatureScene && !centered && (standardSize || lg);
        signature = centered ? new tv.miqat.ui.SignaturePreview(color("lapis-950"), color("lapis-700"),
                color("gold-400"), color("plaster-100"), color("lapis-800")) : null;
        setContentDescription(catalog.label(catalog.data.optJSONObject("text").optJSONObject("preview"),ar));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }
    boolean centered() { return signature != null; }

    private int color(String key){return Color.parseColor((colors!=null&&colors.has(key)?colors:base).optString(key));}
    private void rect(Canvas c,float x,float y,float w,float h,String color){paint.setColor(color(color));paint.setStyle(Paint.Style.FILL);c.drawRoundRect(x,y,x+w,y+h,8,8,paint);}
    private void text(Canvas c,String text,float x,float y,int size,String color){
        boolean eastern="eastern".equals(values.get("display.digits"))||"auto".equals(values.get("display.digits"))&&ar;
        text=tv.miqat.core.DisplayText.INSTANCE.digits(text,eastern);
        paint.setColor(color(color));paint.setTextSize(size);paint.setTypeface(Typeface.DEFAULT);paint.setTextAlign(Paint.Align.CENTER);c.drawText(text,x,y,paint);
    }
    @Override protected void onMeasure(int widthSpec,int heightSpec){int width=MeasureSpec.getSize(widthSpec);setMeasuredDimension(width,resolveSize(Math.round(width*9f/16f),heightSpec));}
    @Override protected void onDraw(Canvas actual) {
        super.onDraw(actual);
        if (signature != null) {
            String prayers = values.get("appearance.prayers");
            int slots = "all".equals(prayers) ? 6 : "both".equals(prayers) ? 2 : "none".equals(prayers) ? 0 : 1;
            boolean eastern = "eastern".equals(values.get("display.digits")) || "auto".equals(values.get("display.digits")) && ar;
            String clock = twelveHour ? (ar ? "2:30 م" : "2:30 PM") : "14:30";
            String mode = values.get("appearance.countdown");
            signature.draw(actual, getWidth(), getHeight(), ar, slots,
                    "compact".equals(mode) ? 1 : "hidden".equals(mode) ? 2 : 0,
                    "bottom".equals(values.get("appearance.compact-position")), signatureScene, ar ? "العصر" : "Asr",
                    DisplayText.INSTANCE.digits("45:00", eastern), DisplayText.INSTANCE.digits(clock, eastern));
            return;
        }
        int save=actual.save();actual.scale(getWidth()/640f,getHeight()/360f);
        Canvas c=actual;rect(c,0,0,640,360,"lapis-900");
        String background=values.get("appearance.background");
        if(background!=null&&!background.equals("solid")&&!background.equals("plain")&&!background.equals("theme")) {
            paint.setColor(color("gold-400"));paint.setAlpha(28);paint.setStrokeWidth(1);paint.setStyle(Paint.Style.STROKE);
            for(int x=-360;x<640;x+=48)c.drawLine(x,0,x+360,360,paint);
            for(int x=0;x<1000;x+=48)c.drawLine(x,0,x-360,360,paint);
            paint.setAlpha(255);paint.setStyle(Paint.Style.FILL);
        }
        text(c,twelveHour?(ar?"2:30 م":"2:30 PM"):"14:30",ar?90:550,45,24,"plaster-100");
        text(c,ar?"غرفة المعيشة":"Living room",320,43,19,"gold-400");
        String layout=values.get("appearance.countdown");
        boolean hidden="hidden".equals(layout),compact="compact".equals(layout);
        String side=values.get("appearance.position");boolean left="left".equals(side)||"auto".equals(side)&&!ar;
        float panelX=left?24:410, center=panelX+103;
        if(!hidden&&!compact) {
            if (sideDial) {
                arch.reset();
                arch.addCircle(center, 172, 88, Path.Direction.CW);
            } else {
                MiqatShape.set(arch,206,183,false);
                arch.offset(panelX,77);
            }
            paint.setColor(color("lapis-800"));paint.setAlpha(Math.round(255*tv.miqat.core.UiContract.INSTANCE.mihrabOpacity(Integer.parseInt(values.getOrDefault("appearance.mihrab-opacity",String.valueOf(tv.miqat.core.UiContract.MIHRAB_OPACITY_DEFAULT))))/100f));c.drawPath(arch,paint);paint.setAlpha(255);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2);paint.setColor(color("gold-400"));c.drawPath(arch,paint);paint.setStyle(Paint.Style.FILL);
            text(c,ar?"العصر":"Asr",center,167,23,"gold-400");text(c,"00:45",center,207,32,"plaster-100");
        }
        if(compact) {float top="bottom".equals(values.get("appearance.compact-position"))?292:76;rect(c,24,top,592,42,"lapis-800");text(c,ar?"العصر  00:45":"Asr  00:45",320,top+28,20,"gold-400");}
        float start=!hidden&&!compact?(left?254:24):24,width=!hidden&&!compact?362:592;
        String prayers=values.get("appearance.prayers");
        if(!"none".equals(prayers)) {
            int count="all".equals(prayers)?5:"both".equals(prayers)?2:1;
            String[] times=twelveHour?TIMES_12:TIMES_24;
            for(int i=0;i<count;i++){float cell=width/count,x=start+(ar?count-1-i:i)*cell;rect(c,x,135,cell-5,55,"lapis-800");text(c,times[i],x+(cell-5)/2,168,15,"plaster-100");}
        }
        int rows="classic".equals(values.get("appearance.favourites"))?1:2;
        for(int r=0;r<rows;r++)for(int i=0;i<4;i++){float cell=width/4;rect(c,start+i*cell,208+r*39,cell-7,30,"lapis-700");}
        text(c,ar?"معاينة تقريبية":"Representative preview",320,337,14,"mist-400");actual.restoreToCount(save);
    }
}

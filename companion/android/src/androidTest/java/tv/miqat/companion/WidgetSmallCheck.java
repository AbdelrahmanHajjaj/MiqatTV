package tv.miqat.companion;

import android.Manifest;
import android.app.Instrumentation;
import android.appwidget.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.os.*;
import android.util.SizeF;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

/** Real provider bounds and one-cell text, with modern and legacy host options. */
final class WidgetSmallCheck {
    static void run(Instrumentation test,boolean captures) throws Exception {
        Context c=test.getTargetContext();android.content.SharedPreferences prefs=PhoneStore.preferences(c);
        String saved=prefs.getString("settings",null);
        android.content.SharedPreferences ui=c.getSharedPreferences("companion",0);String language=ui.getString("language","system");
        MainActivity a=null;AppWidgetHost host=null;
        try {
            Map<String,String> changes=new LinkedHashMap<>();
            changes.put("prayer.location-ready","true");changes.put("prayer.background-location","false");
            changes.put("prayer.location","cairo");changes.put("prayer.latitude","30.0444");changes.put("prayer.longitude","31.2357");
            changes.put("reminders.enabled","false");changes.put("display.clock","12");
            changes.put("display.digits", "auto");
            PhoneStore settings=PhoneStore.read(c).changed(changes);settings.save(c);
            a=LiveUiCheck.launch(test);MainActivity shown=a;
            test.getUiAutomation().adoptShellPermissionIdentity(Manifest.permission.BIND_APPWIDGET);
            host=new AppWidgetHost(a,41940);AppWidgetHost owned=host;
            PhoneUiCheck.on(test,()->{shown.body.removeAllViews();owned.startListening();});
            AppWidgetManager manager=AppWidgetManager.getInstance(c);
            AppWidgetHostView[] circle = {null};
            int circleId = owned.allocateAppWidgetId();
            PhoneUiCheck.check(manager.bindAppWidgetIdIfAllowed(circleId, PrayerWidget.component(c, "circle")),
                    "Cannot bind the countdown circle");
            PhoneUiCheck.on(test, () -> {
                circle[0] = owned.createView(shown, circleId, manager.getAppWidgetInfo(circleId));
                int edge = shown.views.dp(WidgetOptions.CIRCLE_SIZE);
                shown.body.addView(circle[0], new LinearLayout.LayoutParams(edge, edge));
            });
            manager.updateAppWidgetOptions(circleId, bounds(160, 160, true));
            PrayerWidget.update(c, circleId);
            LiveUiCheck.untilUi(test, () -> ring(circle[0]) != null);
            Bitmap[] firstRing = {null};
            PhoneUiCheck.on(test, () -> firstRing[0] = ring(circle[0]));
            long interval = PrayerWidget.RING_REFRESH_INTERVAL_MS;
            long firstRefresh = (System.currentTimeMillis() / interval + 1) * interval;
            String[] resizable = {"next", "day", "strip"};
            for(String preset:resizable) {
                int id=host.allocateAppWidgetId();
                PhoneUiCheck.check(manager.bindAppWidgetIdIfAllowed(id,PrayerWidget.component(c,preset)),"Cannot bind one-cell widget");
                AppWidgetProviderInfo info=manager.getAppWidgetInfo(id);
                PhoneUiCheck.check(info.minResizeWidth<=shown.views.dp(40)+1 && info.minResizeHeight<=shown.views.dp(40)+1,"Provider still blocks one-cell resizing: "+preset);
                if(preset.equals("next") && Build.VERSION.SDK_INT>=31)
                    PhoneUiCheck.check(info.targetCellWidth==1 && info.targetCellHeight==1,"Next prayer does not start at 1x1");
                final AppWidgetHostView[] placed={null};
                PhoneUiCheck.on(test,()->{placed[0]=owned.createView(shown,id,info);shown.body.addView(placed[0],new LinearLayout.LayoutParams(shown.views.dp(96),shown.views.dp(96)));});
                Bundle bounds=bounds(80,80,true);manager.updateAppWidgetOptions(id,bounds);PrayerWidget.update(c,id);
                LiveUiCheck.untilUi(test,()->{
                    TextView label=placed[0].findViewById(R.id.widget_next_label);
                    return label!=null && !label.getText().toString().isEmpty()
                            && placed[0].findViewById(R.id.widget_title).getVisibility()==View.GONE;
                });
            }
            long now=(long)settings.day(System.currentTimeMillis(),0).times[3]+60000;
            for(String lang:new String[]{"en","ar"}) {
                ui.edit().putString("language",lang).commit();
                String widestPrayer=settings.data.prayerName(4,lang.equals("ar"));
                String hijri = tv.miqat.core.DisplayText.INSTANCE.digits(
                        PhoneTime.hijri(settings, now, lang.equals("ar")), lang.equals("ar"));
                PhoneUiCheck.on(test,()->spacing(c,shown,now,lang,hijri,captures));
                PhoneUiCheck.on(test, () -> countdownCircle(c, shown, settings, now, lang, captures));
                for(float font:new float[]{1f,2f}) for(int size:new int[]{100,120}) {
                    Configuration config=new Configuration(c.getResources().getConfiguration());config.fontScale=font;
                    Context scaled=c.createConfigurationContext(config);
                    PhoneUiCheck.on(test,()->{
                        circleLayout(scaled, shown, settings, now, lang, font, size, captures);
                        for(String preset:resizable) for(int edge:new int[]{40,56,80}) for(boolean modern:new boolean[]{false,true}) {
                            WidgetOptions options=new WidgetOptions();options.layout=preset;options.size=size;options.date=true;
                            String original=options.encode();
                            RemoteViews content=PrayerWidget.responsive(scaled,options,bounds(edge,edge,modern));
                            View view=content.apply(scaled,new FrameLayout(scaled));measure(view,shown,edge,edge);
                            PhoneUiCheck.check(view.findViewById(R.id.widget_title).getVisibility()==View.GONE
                                    && view.findViewById(R.id.widget_prayers).getVisibility()==View.GONE
                                    && view.findViewById(R.id.widget_strip).getVisibility()==View.GONE,"One-cell widget did not prioritize next prayer");
                            PhoneUiCheck.check(view.getContentDescription()!=null && view.getContentDescription().length()>0,"Small widget lost accessible full details");
                            // Stress the longest prayer name and a wide 12-hour clock at actual small bounds.
                            content.setTextViewText(R.id.widget_next_label,widestPrayer);
                            content.setTextViewText(R.id.widget_next_time,tv.miqat.core.DisplayText.INSTANCE.digits(edge<72*font?"11:48":"11:48 PM",lang.equals("ar")));
                            view=content.apply(scaled,new FrameLayout(scaled));measure(view,shown,edge,edge);
                            text(view,R.id.widget_next_label,edge,lang,font);text(view,R.id.widget_next_time,edge,lang,font);
                            PhoneUiCheck.check(options.encode().equals(original),"Resize changed widget settings");
                            if(captures && preset.equals("next") && size==100 && font==1f && modern)
                                capture(c,view,lang+"-widget-"+edge);
                        }
                        WidgetOptions options=new WidgetOptions();
                        for(int[] dimensions:new int[][]{{300,400},{500,140},{80,80}}) {
                            View view=PrayerWidget.responsive(scaled,options,bounds(dimensions[0],dimensions[1],true)).apply(scaled,new FrameLayout(scaled));
                            measure(view,shown,dimensions[0],dimensions[1]);
                            String expected=options.fit(dimensions[0],dimensions[1],font);
                            PhoneUiCheck.check((view.findViewById(R.id.widget_prayers).getVisibility()==View.VISIBLE)==(expected.equals("list")||expected.equals("grid"))
                                    && (view.findViewById(R.id.widget_strip).getVisibility()==View.VISIBLE)==expected.equals("strip"),"Widget did not recover detail after resizing");
                        }
                    });
                }
                PhoneUiCheck.on(test,()->{
                    View preview=new RemoteViews(c.getPackageName(),R.layout.widget_preview_next).apply(MainActivity.localized(c),new FrameLayout(shown));
                    measure(preview,shown,80,80);
                    if(captures)capture(c,preview,lang+"-picker-next-small");
                });
            }
            PhoneUiCheck.on(test,()->{
                View accessible=WidgetRenderer.create(c,new WidgetOptions(),40,40,now).apply(c,new FrameLayout(shown));
                String full=PhoneTime.at(c,settings,settings.day(now,0).times[4],PhoneAlarms.arabic(c));
                PhoneUiCheck.check(accessible.getContentDescription().toString().contains(full),"One-cell accessibility lost the full prayer time");
            });
            PhoneUiCheck.check(PhoneAlarms.exact(c), "Enable exact timing for the live ring check");
            PhoneRuntimeCheck.await(test, () -> {
                if (System.currentTimeMillis() < firstRefresh) return false;
                Bitmap current = ring(circle[0]);
                return current != null && !firstRing[0].sameAs(current);
            }, Math.max(15_000, firstRefresh - System.currentTimeMillis() + 15_000),
                    "The hosted ring did not redraw on its next automatic refresh");
            settings.changed(Collections.singletonMap("prayer.location-ready","false")).save(c);
            PhoneUiCheck.on(test,()->{
                View missing=WidgetRenderer.create(c,new WidgetOptions(),40,40,now).apply(c,new FrameLayout(shown));measure(missing,shown,40,40);
                text(missing,R.id.widget_times,40,"missing location",1);
            });
        } finally {
            if(host!=null){AppWidgetHost close=host;PhoneUiCheck.on(test,()->{close.stopListening();close.deleteHost();});}
            test.getUiAutomation().dropShellPermissionIdentity();
            if(a!=null){MainActivity close=a;PhoneUiCheck.on(test,close::finish);}
            android.content.SharedPreferences.Editor restore=prefs.edit();if(saved==null)restore.remove("settings");else restore.putString("settings",saved);
            PhoneUiCheck.check(restore.commit(),"Cannot restore widget settings fixture");
            PhoneUiCheck.check(ui.edit().putString("language",language).commit(),"Cannot restore widget language fixture");
            PhoneAlarms.rebuild(c);PhoneBackgroundLocation.sync(c);
        }
    }

    private static Bitmap ring(View host) {
        ImageView image = host.findViewById(R.id.widget_circle_ring);
        return image != null && image.getDrawable() instanceof android.graphics.drawable.BitmapDrawable
                ? ((android.graphics.drawable.BitmapDrawable) image.getDrawable()).getBitmap() : null;
    }

    private static void circleLayout(Context c, MainActivity a, PhoneStore settings, long now,
            String language, float font, int size, boolean captures) {
        WidgetOptions options = new WidgetOptions();
        options.layout = "circle";
        options.size = size;
        for (int edge : new int[] {112, WidgetOptions.CIRCLE_SIZE}) for (boolean bothDates : new boolean[] {false, true}) {
            options.date = bothDates;
            View view = WidgetRenderer.create(c, options, edge, edge, now).apply(c, new FrameLayout(c));
            measure(view, a, edge, edge);
            TextView time = view.findViewById(R.id.widget_next_time);
            TextView countdown = view.findViewById(R.id.widget_next_remaining);
            ImageView icon = view.findViewById(R.id.widget_next_icon);
            TextView label = view.findViewById(R.id.widget_next_label);
            PhoneUiCheck.check(time.getText().toString().equals(
                            PhoneTime.at(c, settings, settings.day(now, 0).times[4], language.equals("ar"))),
                    "Circle must show the next prayer's scheduled time");
            PhoneUiCheck.check(label.getTextSize() >= time.getTextSize()
                            && countdown.getTop() >= time.getBottom() && countdown.getTextSize() < time.getTextSize(),
                    "Circle hierarchy at " + edge + " dp " + language + " font=" + font + " size=" + size
                            + ": name=" + label.getTextSize() + ", time=" + time.getTextSize()
                            + ", countdown=" + countdown.getTextSize());
            PhoneUiCheck.check(icon.getVisibility() == View.VISIBLE && icon.getDrawable() != null
                            && icon.getParent() == label.getParent(),
                    "The next-prayer icon must appear beside its name");
            for (int id : new int[] {R.id.widget_next_label, R.id.widget_next_time,
                    R.id.widget_next_remaining, R.id.widget_title}) text(view, id, edge, language, font);
            String variant = edge + " dp " + language + " font=" + font + " size=" + size
                    + " bothDates=" + bothDates;
            insideRing(view, view.findViewById(R.id.widget_title), variant);
            insideRing(view, (View) label.getParent(), variant);
            if (captures && edge == WidgetOptions.CIRCLE_SIZE && font == 1 && !bothDates)
                capture(c, view, language + "-circle-" + size);
        }
    }

    private static void insideRing(View root, View content, String variant) {
        Rect bounds = new Rect();
        content.getDrawingRect(bounds);
        ((ViewGroup) root).offsetDescendantRectToMyCoords(content, bounds);
        Bitmap pixels = Bitmap.createBitmap(content.getWidth(), content.getHeight(), Bitmap.Config.ARGB_8888);
        try {
            content.draw(new Canvas(pixels));
            double center = root.getWidth() / 2.0;
            double limit = root.getWidth() * .421;
            for (int y = 0; y < pixels.getHeight(); y++) for (int x = 0; x < pixels.getWidth(); x++) {
                if (Color.alpha(pixels.getPixel(x, y)) > 32)
                    PhoneUiCheck.check(Math.hypot(bounds.left + x - center,
                                    bounds.top + content.getTranslationY() + y - center) < limit,
                            "Circle content intersects the ring: " + variant + " " + content.getClass().getSimpleName());
            }
        } finally {
            pixels.recycle();
        }
    }

    private static void countdownCircle(Context c, MainActivity a, PhoneStore settings, long now,
            String language, boolean captures) {
        WidgetOptions options = new WidgetOptions();
        options.layout = "circle";
        int size = WidgetOptions.CIRCLE_SIZE;
        long maghrib = (long) settings.day(now, 0).times[4];
        int[] arc = new int[2];
        for (int i = 0; i < arc.length; i++) {
            View view = WidgetRenderer.create(c, options, size, size, i == 0 ? now : maghrib - 60_000)
                    .apply(c, new FrameLayout(a));
            measure(view, a, size, size);
            boolean arabic = language.equals("ar");
            try {
                PhoneUiCheck.check(((TextView) view.findViewById(R.id.widget_next_label)).getText()
                                .toString().equals(settings.data.prayerName(4, arabic)),
                        "Circle did not show the next prayer");
            } catch (Exception invalid) {
                throw new AssertionError(invalid);
            }
            text(view, R.id.widget_title, size, language, 1);
            text(view, R.id.widget_next_remaining, size, language, 1);
            Bitmap ring = ((android.graphics.drawable.BitmapDrawable)
                    ((ImageView) view.findViewById(R.id.widget_circle_ring)).getDrawable()).getBitmap();
            for (int x = 0; x < ring.getWidth(); x++)
                for (int y = 0; y < ring.getHeight(); y++)
                    if (Color.alpha(ring.getPixel(x, y)) == 255) arc[i]++;
            if (i == 0 && captures) capture(c, view, language + "-widget-countdown-circle");
        }
        PhoneUiCheck.check(arc[1] > 0 && arc[0] > 3 * arc[1],
                "Circle did not lose progress as the next prayer approached");
    }
    private static void spacing(Context c,MainActivity a,long now,String lang,String hijri,boolean captures) {
        WidgetOptions old = WidgetOptions.from(c, "{}");
        PhoneUiCheck.check(old.format.equals("auto") && old.treatment.equals("custom"),
                "Older widgets must retain the adaptive presentation");
        for (String style : new String[]{"landscape", "paper", "dial"}) {
            for (String format : new String[]{"one", "wide", "pair"}) {
                WidgetOptions choice = new WidgetOptions();
                choice.layout = "next";
                choice.format = format;
                choice.scene = style.equals("landscape") ? "miqat_signature" : "plain";
                choice.treatment = style;
                WidgetOptions saved = WidgetOptions.from(c, choice.encode());
                PhoneUiCheck.check(saved.format.equals(format) && saved.treatment.equals(style)
                        && saved.scene.equals(choice.scene), "Widget presentation changed after saving");
                for (int width : new int[]{380, 80, 380}) {
                    int height = width == 80 ? 80 : 120;
                    View view = WidgetRenderer.create(c, saved, width, height, now).apply(c, new FrameLayout(c));
                    measure(view, a, width, height);
                    PhoneUiCheck.check((view.findViewById(R.id.widget_following_icon) != null)
                            == (width == 380 && format.equals("pair")), "Unexpected second prayer after resizing");
                }
            }
        }
        for(float font:new float[]{1f,2f}) for(String shape:WidgetOptions.SHAPES) {
            Configuration config=new Configuration(c.getResources().getConfiguration());config.fontScale=font;
            Context context=c.createConfigurationContext(config);
            WidgetOptions options=new WidgetOptions();options.layout="next";options.shape=shape;options.scene="miqat_signature";
            for(int[] dimensions:new int[][]{{340,80},{340,100},{340,180},{80,320},{80,80}}) {
                int width=dimensions[0],height=dimensions[1];
                View view=WidgetRenderer.create(context,options,width,height,now).apply(context,new FrameLayout(context));measure(view,a,width,height);
                TextView title=view.findViewById(R.id.widget_title),remaining=view.findViewById(R.id.widget_next_remaining);
                if(width>200 || height>200) {
                    PhoneUiCheck.check(title.getVisibility()==View.VISIBLE,"Wide one-row widget hides the Hijri date despite available width");
                    PhoneUiCheck.check(title.getText().toString().equals(hijri),"Widget date is not the real Hijri date");
                    text(view,R.id.widget_title,width,lang,font);inside(view,title);
                    if (width > 200) {
                        // Two prayers now flank a central timer. The date has its own full-width line.
                        Rect timer = new Rect();
                        remaining.getDrawingRect(timer);
                        ((ViewGroup) view).offsetDescendantRectToMyCoords(remaining, timer);
                        Rect date = new Rect();
                        title.getDrawingRect(date);
                        ((ViewGroup) view).offsetDescendantRectToMyCoords(title, date);
                        PhoneUiCheck.check(Math.abs(timer.centerX() - view.getWidth() / 2) <= 2
                                && timer.bottom <= date.top,
                                "Timer must be centred above the Hijri date");
                        for (int id : new int[]{R.id.widget_next_icon, R.id.widget_following_icon, R.id.widget_progress}) {
                            ImageView icon = view.findViewById(id);
                            PhoneUiCheck.check(icon != null && icon.getDrawable() != null && icon.getWidth() > 0
                                    && icon.getHeight() > 0 && icon.getVisibility() == View.VISIBLE,
                                    "Wide widget lost a prayer icon or progress ring");
                        }
                        for (int id : new int[]{R.id.widget_following_label, R.id.widget_following_time}) {
                            text(view, id, width, lang, font);
                            inside(view, view.findViewById(id));
                        }
                    }
                }
                PhoneUiCheck.check(remaining.getVisibility()==View.VISIBLE && !remaining.getText().toString().isEmpty(),"Available widget space lost its countdown");
                for(int id:new int[]{R.id.widget_next_label,R.id.widget_next_time,R.id.widget_next_remaining}) {
                    text(view,id,width,lang,font);inside(view,view.findViewById(id));
                }
                if(width>200 && height>=100 && font==1f)
                    PhoneUiCheck.check(remaining.getTextSize()/c.getResources().getDisplayMetrics().density>=13,"Countdown is still unnecessarily small");
                if(captures && font==1f && shape.equals("rounded"))capture(c,view,lang+"-widget-spacing-"+width+"x"+height);
            }
            View reused=null;
            for(int[] dimensions:new int[][]{{80,80},{340,80},{80,80},{340,180}}) {
                RemoteViews content=WidgetRenderer.create(context,options,dimensions[0],dimensions[1],now);
                if(reused==null)reused=content.apply(context,new FrameLayout(context));else content.reapply(context,reused);
                measure(reused,a,dimensions[0],dimensions[1]);
                PhoneUiCheck.check((reused.findViewById(R.id.widget_next_wide_row)!=null)==(dimensions[0]>200),"Host reused the previous size's prayer layout");
                for(int id:new int[]{R.id.widget_next_label,R.id.widget_next_time,R.id.widget_next_remaining})text(reused,id,dimensions[0],lang,font);
            }
        }
    }
    private static void inside(View root,TextView text) {
        Rect bounds=new Rect();text.getDrawingRect(bounds);((ViewGroup)root).offsetDescendantRectToMyCoords(text,bounds);
        PhoneUiCheck.check(new Rect(0,0,root.getWidth(),root.getHeight()).contains(bounds),"Widget text leaves actual host bounds: "+text.getText()+" "+bounds);
        Bitmap pixels=Bitmap.createBitmap(text.getWidth(),text.getHeight(),Bitmap.Config.ARGB_8888);text.draw(new Canvas(pixels));
        float radius=Math.min(root.getResources().getDisplayMetrics().density*28,Math.min(root.getWidth(),root.getHeight())/2f);
        try {
            for(int y=0;y<pixels.getHeight();y++)for(int x=0;x<pixels.getWidth();x++)if(Color.alpha(pixels.getPixel(x,y))>16) {
                float px=bounds.left+x+.5f,py=bounds.top+y+.5f;
                float dx=Math.max(radius-px,px-(root.getWidth()-radius)),dy=Math.max(radius-py,py-(root.getHeight()-radius));
                PhoneUiCheck.check(dx<=0 || dy<=0 || dx*dx+dy*dy<=radius*radius,"Launcher rounding cuts widget text: "+text.getText());
            }
        }finally{pixels.recycle();}
    }
    private static Bundle bounds(int width,int height,boolean modern) {
        Bundle bounds=new Bundle();bounds.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,width);bounds.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,width);
        bounds.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,height);bounds.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,height);
        if(modern && Build.VERSION.SDK_INT>=31){ArrayList<SizeF> sizes=new ArrayList<>();sizes.add(new SizeF(width,height));bounds.putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES,sizes);}return bounds;
    }
    private static void measure(View view,MainActivity a,int width,int height) {
        view.measure(View.MeasureSpec.makeMeasureSpec(a.views.dp(width),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(a.views.dp(height),View.MeasureSpec.EXACTLY));view.layout(0,0,a.views.dp(width),a.views.dp(height));
    }
    private static void text(View view,int id,int edge,String lang,float font) {
        TextView text=view.findViewById(id);
        PhoneUiCheck.check(text.getVisibility()==View.VISIBLE && text.getLayout()!=null && !text.getText().toString().isEmpty(),"Empty small widget text");
        PhoneUiCheck.check(text.getLayout().getHeight()<=text.getHeight()-text.getCompoundPaddingTop()-text.getCompoundPaddingBottom(),
                "Clipped widget height: " + text.getResources().getResourceEntryName(id) + " " + edge
                        + " " + lang + " font=" + font + " text=" + text.getText()
                        + " layout=" + text.getLayout().getHeight() + " view=" + text.getHeight());
        PhoneUiCheck.check(text.getLayout().getLineEnd(text.getLayout().getLineCount()-1)>=text.getText().length(),"Widget cut off its last text line");
        for(int line=0;line<text.getLayout().getLineCount();line++)
            PhoneUiCheck.check(text.getLayout().getEllipsisCount(line)==0
                            && text.getLayout().getLineMax(line)<=text.getWidth()-text.getCompoundPaddingLeft()-text.getCompoundPaddingRight()+1,
                    "Clipped widget width: " + text.getResources().getResourceEntryName(id) + " " + edge
                            + " " + lang + " font=" + font + " text=" + text.getText()
                            + " line=" + text.getLayout().getLineMax(line) + " view=" + text.getWidth());
    }
    private static void capture(Context c,View view,String name) {
        Bitmap image=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);view.draw(new Canvas(image));
        try(FileOutputStream file=new FileOutputStream(new File(c.getExternalFilesDir(null),name+".png"))){image.compress(Bitmap.CompressFormat.PNG,100,file);}catch(IOException failure){throw new AssertionError(failure);}finally{image.recycle();}
    }
}

package org.megamix.launcher;

import android.app.Activity;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.hardware.input.InputManager;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;

import static android.view.KeyEvent.*;
import static android.view.MotionEvent.AXIS_BRAKE;
import static android.view.MotionEvent.AXIS_GAS;
import static android.view.MotionEvent.AXIS_HAT_X;
import static android.view.MotionEvent.AXIS_HAT_Y;
import static android.view.MotionEvent.AXIS_LTRIGGER;
import static android.view.MotionEvent.AXIS_RTRIGGER;

public final class ControllerEditor extends Activity implements InputManager.InputDeviceListener {
    private static final int[] KEYS={KEYCODE_BUTTON_B,KEYCODE_BUTTON_A,KEYCODE_BUTTON_Y,KEYCODE_BUTTON_X,
        KEYCODE_BUTTON_THUMBL,KEYCODE_BUTTON_THUMBR,KEYCODE_BUTTON_L1,KEYCODE_BUTTON_R1,
        KEYCODE_BUTTON_L2,KEYCODE_BUTTON_R2,KEYCODE_BUTTON_START,KEYCODE_BUTTON_SELECT,
        KEYCODE_DPAD_LEFT,KEYCODE_DPAD_UP,KEYCODE_DPAD_RIGHT,KEYCODE_DPAD_DOWN};
    private final Map<String,String> drafts=new HashMap<>();
    private final Map<String,String> names=new LinkedHashMap<>();
    private int heldKeys,heldAxes,lit;
    private final TextView[] bindings=new TextView[16];

    private final Set<Integer> consumed=new HashSet<>();
    private InputManager manager;
    private TextView status,device,clear;
    private String selected="ALL";
    private int waiting=-1;
    private final Runnable timeout=()->cancel("No input received. Select a button to try again.");
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout box(boolean row){
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    private LinearLayout.LayoutParams weight(boolean horizontal){
        return new LinearLayout.LayoutParams(horizontal?0:-1,horizontal?-1:0,1);
    }
    private Typeface regular,bold;
    private static final int FACE=0xffc0c0c0, INK=0xff000000, NAVY=0xff000080;
    private final class Bevel extends Drawable {
        final boolean sunken,well;
        final Paint paint=new Paint();
        Bevel(boolean sunken,boolean well){this.sunken=sunken;this.well=well;}
        @Override public void draw(Canvas c){
            Rect r=getBounds(); int p=dp(1);
            boolean down=sunken || (getCallback() instanceof View && ((View)getCallback()).isPressed());
            paint.setColor(well?0xff808080:FACE);c.drawRect(r,paint);
            int[] edges=down?new int[]{0xff808080,-1,INK,0xffdfdfdf}:new int[]{-1,INK,0xffdfdfdf,0xff808080};
            for(int i=0;i<2;i++){
                int l=r.left+i*p,t=r.top+i*p,b=r.bottom-i*p,w=r.right-i*p;
                paint.setColor(edges[i*2]);c.drawRect(l,t,w,t+p,paint);c.drawRect(l,t,l+p,b,paint);
                paint.setColor(edges[i*2+1]);c.drawRect(l+p,b-p,w,b,paint);c.drawRect(w-p,t+p,w,b,paint);
            }
            if(getCallback() instanceof View && ((View)getCallback()).isFocused()){
                paint.setColor(INK);
                for(int x=r.left+4*p;x<r.right-4*p;x+=2*p){
                    c.drawRect(x,r.top+4*p,x+p,r.top+5*p,paint);
                    c.drawRect(x,r.bottom-5*p,x+p,r.bottom-4*p,paint);
                }
            }
        }
        @Override public boolean isStateful(){return true;}
        @Override protected boolean onStateChange(int[] states){invalidateSelf();return true;}
        @Override public void setAlpha(int a){}
        @Override public void setColorFilter(ColorFilter f){}
        @Override public int getOpacity(){return PixelFormat.OPAQUE;}
    }
    private TextView label(String name,int size,int color){
        TextView t=new TextView(this);t.setText(name);t.setTextColor(color);t.setTextSize(size);
        t.setGravity(Gravity.CENTER_VERTICAL);t.setSingleLine(true);t.setEllipsize(TextUtils.TruncateAt.END);
        t.setIncludeFontPadding(false);t.setTypeface(regular);return t;
    }
    private TextView action(String title,Runnable run){
        TextView t=label(title,16,INK);t.setGravity(Gravity.CENTER);t.setFocusable(true);
        t.setPadding(dp(13),0,dp(13),0);t.setBackground(new Bevel(false,false));
        t.setOnClickListener(v->run.run());return t;
    }
    private void gap(LinearLayout row){row.addView(new Space(this),dp(7),dp(1));}
    private final TextView[] switches=new TextView[3];
    private final Drawable[] ticks=new Drawable[3];
    private ControllerDiagram diagram;
    private static final String[] OPTIONS={"Swap sticks","Invert Y","Invert Y"};
    private TextView option(int i){
        TextView t=action("",()->{
            char[] map=map().toCharArray();
            map[16+i]=map[16+i]=='1'?'0':'1';drafts.put(selected,new String(map));
            cancel("Choose Save to apply your changes.");
        });
        t.setPadding(dp(8),0,dp(4),0);t.setGravity(Gravity.CENTER_VERTICAL);
        t.setCompoundDrawablePadding(dp(7));switches[i]=t;return t;
    }
    private Drawable tick(boolean checked){
        Bitmap b=Bitmap.createBitmap(dp(16),dp(16),Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(b);
        Bevel edge=new Bevel(true,false);edge.setBounds(0,0,b.getWidth(),b.getHeight());edge.draw(c);
        Paint p=new Paint();p.setColor(Color.WHITE);
        c.drawRect(dp(2),dp(2),dp(14),dp(14),p);
        if(checked){
            p.setColor(INK);p.setStrokeWidth(dp(2));
            c.drawLine(dp(4),dp(8),dp(7),dp(11),p);c.drawLine(dp(6),dp(11),dp(12),dp(5),p);
        }
        BitmapDrawable d=new BitmapDrawable(getResources(),b);d.setBounds(0,0,dp(16),dp(16));return d;
    }
    private LinearLayout group(String name){
        LinearLayout l=box(false);l.setBackground(new Bevel(false,false));l.setPadding(dp(6),dp(3),dp(6),dp(5));
        TextView h=label(name,15,NAVY);h.setTypeface(bold);h.setGravity(Gravity.CENTER);
        l.addView(h,-1,dp(22));return l;
    }
    private TextView binding(int target){
        TextView t=action("",()->listen(target));
        t.setOnLongClickListener(v->{waiting=target;assign(-1);return true;});
        t.setSingleLine(false);t.setMaxLines(2);t.setPadding(dp(2),dp(2),dp(2),dp(2));
        t.setAutoSizeTextTypeUniformWithConfiguration(9,16,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        bindings[target]=t;return t;
    }
    private LinearLayout pair(int target){
        LinearLayout row=box(true);
        TextView name=label(PadBindings.TARGET[target],15,INK);name.setGravity(Gravity.CENTER);name.setTypeface(bold);
        name.setOnClickListener(v->listen(target));
        row.addView(name,dp(27),-1);row.addView(binding(target),weight(true));return row;
    }
    private LinearLayout diamond(boolean face){
        LinearLayout column=group(face?"Face buttons":"D-pad");
        int[] order=face?new int[]{2,3,0,1}:new int[]{13,12,14,15};
        for(int i=0;i<3;i++){
            LinearLayout row=box(true);
            if(i==1){
                row.addView(binding(order[1]),weight(true));gap(row);row.addView(binding(order[2]),weight(true));
            }else{
                row.addView(new Space(this),new LinearLayout.LayoutParams(0,1,.46f));
                row.addView(binding(i==0?order[0]:order[3]),weight(true));
                row.addView(new Space(this),new LinearLayout.LayoutParams(0,1,.46f));
            }
            LinearLayout.LayoutParams lp=weight(false);lp.topMargin=dp(1);
            column.addView(row,lp);
        }
        return column;
    }
    private LinearLayout stick(int index){
        LinearLayout col=group(index==0?"Left stick":"Right stick");
        LinearLayout row=box(true);
        TextView click=label("Press",15,INK);click.setGravity(Gravity.CENTER);
        row.addView(click,dp(51),-1);row.addView(binding(4+index),weight(true));
        col.addView(row,weight(false));
        LinearLayout.LayoutParams lp=weight(false);lp.topMargin=dp(3);
        col.addView(option(1+index),lp);
        return col;
    }
    private LinearLayout side(int index){
        LinearLayout col=box(false);
        LinearLayout.LayoutParams big=weight(false);big.weight=1.38f;
        if(index==0)col.addView(stick(0),weight(false));else col.addView(diamond(true),big);
        col.addView(new Space(this),1,dp(4));
        if(index==0)col.addView(diamond(false),big);else col.addView(stick(1),weight(false));
        return col;
    }
    private LinearLayout middle(){
        LinearLayout col=box(false);
        LinearLayout shoulders=box(true);
        for(int target:new int[]{6,11,10,7})shoulders.addView(pair(target),weight(true));
        col.addView(shoulders,-1,dp(34));
        LinearLayout main=box(true);
        main.setPadding(0,dp(4),0,0);
        main.setGravity(Gravity.TOP);
        main.addView(trigger(8),dp(57),dp(64));
        diagram=new ControllerDiagram();
        gap(main);main.addView(diagram,weight(true));gap(main);
        main.addView(trigger(9),dp(57),dp(64));
        col.addView(main,weight(false));return col;
    }
    private LinearLayout trigger(int id){
        LinearLayout col=group(PadBindings.TARGET[id]);col.addView(binding(id),weight(false));return col;
    }
    // Image coordinates are normalized to the supplied 434 x 313 drawing.
    // The switches in the picture and the raised buttons share one binding.
    private final class ControllerDiagram extends View {
        final float[][] hit={{366,97},{330,128},{330,66},{295,97},{85,96},{270,158},
                {79,-20},{355,-20},{151,-20},{283,-20},{266,63},{153,63},{116,158},{139,136},{161,158},{139,180}};
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        final PorterDuffColorFilter white=new PorterDuffColorFilter(Color.WHITE,PorterDuff.Mode.SRC_IN);
        final RectF rect=new RectF();
        Bitmap drawing;
        ControllerDiagram(){
            super(ControllerEditor.this);
            setContentDescription("Switch controller. Select a button in the picture to bind it.");
            setBackground(new Bevel(true,true));
            try(java.io.InputStream stream=getAssets().open("switch controller.png")){
                drawing=BitmapFactory.decodeStream(stream);
            }catch(java.io.IOException ignored){}
            setOnTouchListener((v,e)->{
                if(e.getActionMasked()==MotionEvent.ACTION_UP && !rect.isEmpty()){
                    float x=(e.getX()-rect.left)*434/rect.width();
                    float y=(e.getY()-rect.top)*313/rect.height();
                    int choice=-1;float best=40*40;
                    for(int i=0;i<hit.length;i++){
                        float dx=x-hit[i][0],dy=y-hit[i][1],d=dx*dx+dy*dy;
                        if(d<best){best=d;choice=i;}
                    }
                    if(choice>=0)listen(choice);
                    performClick();
                }
                return true;
            });
        }
        @Override public boolean performClick(){super.performClick();return true;}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            if(drawing==null)return;
            float w=getWidth(),h=getHeight(),s=Math.min((w-dp(12))/434f,(h-dp(12))/354f);
            if(s<=0)return;
            float top=(h-354*s)/2+41*s;
            rect.set((w-434*s)/2,top,(w+434*s)/2,top+313*s);
            int mask=lit|(waiting<0?0:1<<waiting);
            paint.setTextAlign(Paint.Align.CENTER);paint.setTypeface(bold);paint.setTextSize(25*s);
            for(int i=0;i<hit.length;i++){
                boolean on=(mask&(1<<i))!=0;
                float x=rect.left+hit[i][0]*s,y=rect.top+hit[i][1]*s;
                if(i>=6 && i<=9){
                    paint.setColor(Color.WHITE);
                    c.drawRoundRect(x-33*s,y-17*s,x+33*s,y+17*s,10*s,10*s,paint);
                    paint.setColor(on?0xff0055ef:0xff666666);
                    c.drawRoundRect(x-30*s,y-14*s,x+30*s,y+14*s,8*s,8*s,paint);
                    paint.setColor(Color.WHITE);
                    c.drawText(PadBindings.TARGET[i],x,y-(paint.ascent()+paint.descent())/2,paint);
                }else if(on){
                    paint.setColor(0xff0055ef);
                    c.drawCircle(x,y,(i==4||i==5?35:i>=10?14:19)*s,paint);
                }
            }
            // The supplied line art is transparent. Tint just its strokes in the UI.
            paint.setColorFilter(white);
            c.drawBitmap(drawing,null,rect,paint);
            paint.setColorFilter(null);
        }
    }

    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        manager=(InputManager)getSystemService(Context.INPUT_SERVICE);
        regular=Typeface.createFromAsset(getAssets(),"MSW98UI-Regular.ttf");
        bold=Typeface.createFromAsset(getAssets(),"MSW98UI-Bold.ttf");
        getWindow().getDecorView().setSystemUiVisibility(5894);
        LinearLayout page=box(false);
        page.setPadding(dp(4),dp(4),dp(4),dp(5));
        page.setBackground(new Bevel(false,false));
        LinearLayout bar=box(true);
        bar.setPadding(dp(5),dp(3),dp(4),dp(3));
        bar.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{NAVY,0xff1084d0}));
        ImageView icon=new ImageView(this);
        try(java.io.InputStream stream=getAssets().open("icons/joystick.png")){
            BitmapDrawable art=new BitmapDrawable(getResources(),BitmapFactory.decodeStream(stream));
            art.setFilterBitmap(false);icon.setImageDrawable(art);
        }catch(java.io.IOException ignored){}
        bar.addView(icon,dp(24),dp(24));gap(bar);
        TextView title=label("Controller Settings",17,Color.WHITE);
        title.setTypeface(bold);bar.addView(title,weight(true));
        TextView close=action("×",this::finish);close.setContentDescription("Close without saving");
        close.setTypeface(Typeface.DEFAULT_BOLD);close.setTextSize(21);close.setPadding(0,0,0,0);
        bar.addView(close,dp(29),-1);page.addView(bar,-1,dp(32));
        LinearLayout toolbar=box(true);toolbar.setPadding(dp(5),dp(5),dp(5),dp(5));
        toolbar.addView(label("Controller",16,INK));gap(toolbar);
        device=action("",this::nextDevice);device.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.addView(device,weight(true));gap(toolbar);
        toolbar.addView(option(0),dp(125),-1);gap(toolbar);
        toolbar.addView(action("Refresh",this::refresh),dp(90),-1);
        page.addView(toolbar,-1,dp(43));
        ScrollView scroll=new ScrollView(this);
        LinearLayout grid=box(true);grid.setPadding(dp(6),dp(6),dp(6),dp(6));
        grid.setBackground(new Bevel(true,false));
        LinearLayout.LayoutParams center=weight(true);center.weight=1.86f;
        grid.addView(side(0),weight(true));gap(grid);
        grid.addView(middle(),center);gap(grid);grid.addView(side(1),weight(true));
        grid.setMinimumHeight(dp(224));scroll.setFillViewport(true);scroll.addView(grid,-1,-2);
        page.addView(scroll,weight(false));
        LinearLayout footer=box(true);footer.setPadding(dp(4),dp(5),dp(4),0);
        footer.addView(action("Restore default",()->{
            drafts.put(selected,PadBindings.DEFAULT);cancel("Default 1.0 layout restored. Choose Save to apply.");
        }),-2,-1);
        gap(footer);
        clear=action("Clear binding",()->assign(-1));footer.addView(clear,-2,-1);gap(footer);
        status=label("",14,INK);status.setSingleLine(false);status.setMaxLines(2);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setAutoSizeTextTypeUniformWithConfiguration(10,15,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        status.setBackground(new Bevel(true,false));status.setPadding(dp(7),0,dp(5),0);
        footer.addView(status,weight(true));gap(footer);
        footer.addView(action("Cancel",this::finish),dp(82),-1);gap(footer);
        TextView save=action("Save",this::save);save.setTypeface(bold);
        footer.addView(save,dp(82),-1);
        page.addView(footer,-1,dp(43));
        setContentView(page);
    }
    private String map(){return drafts.computeIfAbsent(selected,k->ControllerProfiles.read(this,k));}
    private void refresh(){
        heldKeys=heldAxes=lit=0;
        names.clear();
        for(int id:manager.getInputDeviceIds()){
            InputDevice d=manager.getInputDevice(id);String k=ControllerProfiles.key(d);
            if(k!=null)names.put(k,d.getName());
        }
        if(!names.containsKey(selected))selected=names.isEmpty()?"ALL":names.keySet().iterator().next();
        device.setText(names.getOrDefault(selected,"No controller connected")+(names.size()>1?"   ▼":""));
        cancel(names.isEmpty()?"Connect a controller to assign buttons.":"Tap a Switch action, then press a button.");
    }
    private void nextDevice(){
        if(names.size()<2){refresh();return;}
        List<String> keys=new ArrayList<>(names.keySet());
        selected=keys.get((keys.indexOf(selected)+1)%keys.size());refresh();
    }
    private void preview(){
        int next=PadBindings.targets(map(),heldKeys|heldAxes);
        if(next!=lit){lit=next;diagram.invalidate();}
    }
    private void draw(){
        clear.setEnabled(waiting>=0);clear.setAlpha(waiting<0?.45f:1f);
        String m=map();
        lit=PadBindings.targets(m,heldKeys|heldAxes);
        diagram.invalidate();
        for(int i=0;i<3;i++){
            boolean checked=m.charAt(16+i)=='1';
            switches[i].setText(OPTIONS[i]);
            if(ticks[i]==null || (ticks[i].getLevel()!=0)!=checked){
                ticks[i]=tick(checked);ticks[i].setLevel(checked?1:0);
                switches[i].setCompoundDrawables(ticks[i],null,null,null);
            }
            switches[i].setContentDescription(OPTIONS[i]+(checked?", checked":", unchecked"));
            switches[i].setTextColor(checked?NAVY:INK);
            switches[i].setBackground(new Bevel(checked,false));
        }
        for(int i=0;i<16;i++){
            boolean active=i==waiting;
            String value=active?"Waiting for input…":PadBindings.label(m,i);
            String shown=i<4||i>=12?PadBindings.TARGET[i]+" = "+value:value;
            bindings[i].setText(active?"Waiting for\ninput…":shown);
            bindings[i].setTextColor(active?Color.WHITE:value.equals("None")?0xff666666:INK);
            bindings[i].setContentDescription(PadBindings.TARGET[i]+" = "+value);
            if(active)bindings[i].setBackgroundColor(NAVY);else bindings[i].setBackground(new Bevel(false,false));
        }
    }
    private void cancel(String msg){
        status.removeCallbacks(timeout);waiting=-1;status.setText(msg);draw();
    }
    private void listen(int target){
        if(waiting==target){cancel("Binding canceled.");return;}
        waiting=target;status.removeCallbacks(timeout);
        status.setText(PadBindings.TARGET[target]+" = Waiting for input…    Press Back to cancel.");
        status.postDelayed(timeout,15000);draw();
    }
    private void assign(int src){
        if(waiting<0)return;
        String old=map();
        int previous=src<0?-1:Character.digit(old.charAt(src),16);
        String changed=PadBindings.bind(old,waiting,src);
        drafts.put(selected,changed);
        String moved=previous>=0&&previous!=waiting?"   Moved from "+PadBindings.TARGET[previous]+".":"";
        cancel(PadBindings.TARGET[waiting]+" = "+PadBindings.label(changed,waiting)+moved+"   Choose Save to apply.");
    }
    private void save(){
        for(Map.Entry<String,String> e:drafts.entrySet()){
            if(!ControllerProfiles.save(this,e.getKey(),e.getValue())){cancel("Could not save this controller.");return;}
        }
        cancel("Layout saved. Applies on the next game launch.");
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        int code=e.getKeyCode();
        if(e.getAction()==ACTION_UP && consumed.remove(code))return true;
        if(waiting>=0 && code==KEYCODE_BACK){
            if(e.getAction()==ACTION_DOWN){consumed.add(code);cancel("Binding canceled.");}
            return true;
        }
        if(consumed.contains(code))return true;
        String key=ControllerProfiles.key(e.getDevice());
        if(selected.equals(key) || (waiting<0 && "ALL".equals(selected) && e.isFromSource(InputDevice.SOURCE_GAMEPAD))){
            for(int i=0;i<KEYS.length;i++)if(KEYS[i]==code){
                int bit=1<<i;
                boolean fresh=((heldKeys|heldAxes)&bit)==0;
                if(e.getAction()==ACTION_UP)heldKeys&=~bit;
                else if(e.getAction()==ACTION_DOWN){
                    heldKeys|=bit;
                    if(waiting>=0 && fresh && e.getRepeatCount()==0)assign(i);
                }
                preview();
                return true;
            }
        }
        if(waiting>=0 && key!=null){
            if(e.getAction()==ACTION_DOWN && e.getRepeatCount()==0){
                consumed.add(code);
                if(!key.equals(selected)){status.setText("Press a button on the selected controller.");return true;}
                status.setText("Unsupported button. Try a face button, shoulder, trigger, D-pad or stick click.");
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }
    @Override public boolean dispatchGenericMotionEvent(MotionEvent e){
        if(e.isFromSource(InputDevice.SOURCE_JOYSTICK) && selected.equals(ControllerProfiles.key(e.getDevice()))){
            int mask=PadBindings.axes(Math.max(e.getAxisValue(AXIS_LTRIGGER),e.getAxisValue(AXIS_BRAKE)),
                Math.max(e.getAxisValue(AXIS_RTRIGGER),e.getAxisValue(AXIS_GAS)),e.getAxisValue(AXIS_HAT_X),e.getAxisValue(AXIS_HAT_Y));
            if(e.getActionMasked()==MotionEvent.ACTION_CANCEL)mask=0;
            int fresh=mask&~(heldAxes|heldKeys);
            if(mask!=heldAxes){
                heldAxes=mask;
                if(waiting>=0 && fresh!=0)assign(Integer.numberOfTrailingZeros(fresh));
                preview();
            }
            return true;
        }
        return super.dispatchGenericMotionEvent(e);
    }
    @Override public void onInputDeviceAdded(int id){refresh();}
    @Override public void onInputDeviceChanged(int id){if(waiting<0)refresh();}
    @Override public void onInputDeviceRemoved(int id){consumed.clear();refresh();}
    @Override protected void onResume(){super.onResume();manager.registerInputDeviceListener(this,null);refresh();}
    @Override protected void onPause(){
        manager.unregisterInputDeviceListener(this);status.removeCallbacks(timeout);waiting=-1;
        heldKeys=heldAxes=lit=0;consumed.clear();super.onPause();
    }
}

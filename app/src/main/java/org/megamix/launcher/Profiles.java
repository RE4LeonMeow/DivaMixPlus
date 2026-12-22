package org.megamix.launcher;

import android.app.Activity;
import android.content.*;
import android.webkit.WebView;
import android.net.Uri;
import java.io.*;
import java.util.*;
import org.json.*;

// Portable presets never contain local paths, pack IDs, save profiles, or driver choices.
final class Profiles {
    private static final String FLAGS="sss taa noReflections noShadows noSelfShadow noDof skipLogos noLyrics japanese noMovie noHands challenge difficultyTest ftUi ftLight ftFull oversample profilePasses directPresent";
    private static final Map<String,int[]> CHOICES=new LinkedHashMap<>();
    static {
        CHOICES.put("scale",new int[]{300,400,500,600,667,675,750,800,900,1000});
        CHOICES.put("ramTarget",new int[]{2048,2304,2560,2816,3072,3328,3584,3840,4096,4608,5120,5632,6144,6656,7168,7680,8192,10240,12288});
        CHOICES.put("upscale",new int[]{1080,1440});
        CHOICES.put("shadowMap",new int[]{512,768});
        CHOICES.put("reflect",new int[]{256,512,1024});
        CHOICES.put("refract",CHOICES.get("reflect"));
        CHOICES.put("fps",new int[]{30,60,90,120,180,240});
        CHOICES.put("refresh",new int[]{90,120,180,240});
    }
    private static final String RANGES="tone:3 exposure:500 gamma:300 saturation:100 pse:100 shadowStrength:100 reflectQuality:100 subpixel:100 edge:100 edgeMin:100 aa:2 filter:5 dim:85 memory:1 touchMode:1 modelFix:1";
    static boolean validRamTarget(int mb){return valid("ramTarget",mb);}
    private static boolean valid(String k,int x){
        if(CHOICES.containsKey(k)){
            for(int v:CHOICES.get(k))if(x==v)return true;
            return false;
        }
        if(Arrays.asList(FLAGS.split(" ")).contains(k))return x==1;
        for(String rule:RANGES.split(" ")){
            String[] parts=rule.split(":");
            if(k.equals(parts[0]))return x>=(k.equals("gamma")?10:k.equals("edge")?1:0) && x<=Integer.parseInt(parts[1]);
        }
        return false;
    }
    private static String kind(boolean pad){return pad?"mikucontrols":"mikusettings";}
    private static void exportFile(Context c,Uri dest,boolean pad,String snapshot)throws Exception{
        JSONObject values=new JSONObject(),src=new JSONObject(snapshot);
        if(pad){
            for(String id:LayoutEditor.IDS)if(src.has(id)){
                JSONArray box=src.getJSONArray(id);
                LayoutEditor.decode(box);
                values.put(id,box);
            }
        }else{
            for(Iterator<String> it=src.keys();it.hasNext();){
                String k=it.next();
                int v=src.optInt(k,-1);
                if(valid(k,v))values.put(k,v);
            }
            if(!values.has("fps"))values.put("fps",60);
        }
        JSONObject profile=new JSONObject().put("format",kind(pad)).put("version",1).put("values",values);
        try(OutputStream out=c.getContentResolver().openOutputStream(dest,"wt")){
            if(out==null)throw new IOException();
            out.write(profile.toString(2).getBytes("UTF-8"));
        }
    }
    static JSONObject read(Context c,Uri uri,boolean pad)throws Exception{
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        try(InputStream in=c.getContentResolver().openInputStream(uri)){
            if(in==null)throw new IOException();
            byte[] buf=new byte[4096];
            for(int n;(n=in.read(buf))>0;){
                if(data.size()+n>32768)throw new IOException();
                data.write(buf,0,n);
            }
        }
        String text=data.toString("UTF-8");
        // Presets only need two object levels and one numeric array.
        int depth=0;
        for(char ch:text.toCharArray()){
            if((ch=='{'||ch=='[') && ++depth>4)throw new IOException();
            if((ch=='}'||ch==']') && --depth<0)throw new IOException();
        }
        JSONTokener parser=new JSONTokener(text);
        JSONObject profile=new JSONObject(parser);
        if(parser.nextClean()!=0 || !kind(pad).equals(profile.getString("format")) || profile.getInt("version")!=1)throw new IOException();
        JSONObject values=profile.getJSONObject("values");
        for(Iterator<String> it=values.keys();it.hasNext();){
            String key=it.next();
            if(pad){
                if(!Arrays.asList(LayoutEditor.IDS).contains(key))throw new IOException();
                JSONArray box=values.getJSONArray(key);
                for(int i=0;i<box.length();i++)if(!(box.get(i) instanceof Number))throw new IOException();
                LayoutEditor.decode(box);
            }else if(!(values.get(key) instanceof Integer) || !valid(key,values.getInt(key)))throw new IOException();
        }
        if(!pad && values.optInt("oversample")==1 && (values.optInt("scale",1000)!=1000 || values.has("upscale")))throw new IOException();
        if(!pad && (!values.has("fps") || values.has("upscale") && values.optInt("scale",1000)!=1000))throw new IOException();
        return values;
    }
    // Each editor owns its picker. Import modifies the open draft only.
    private final Activity host;
    private final WebView view;
    private final boolean pad;
    private String pending;
    private boolean picking;
    private static final int OPEN=20,CREATE=21;

    Profiles(Activity host,WebView view,boolean pad){
        this.host=host;this.view=view;this.pad=pad;
    }
    void pick(String snapshot){
        if(picking || host.isFinishing() || host.isDestroyed())return;
        boolean save=snapshot!=null;
        Intent picker=new Intent(save?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType(save?"application/octet-stream":"*/*");
        if(save)picker.putExtra(Intent.EXTRA_TITLE,"DivaMix."+kind(pad));
        pending=snapshot;picking=true;
        try{host.startActivityForResult(picker,save?CREATE:OPEN);}
        catch(ActivityNotFoundException e){done(null,"No file picker available.");}
    }
    boolean result(int code,int result,Intent data){
        if(code!=OPEN && code!=CREATE)return false;
        String snapshot=pending;pending=null;
        if(!picking || result!=Activity.RESULT_OK || data==null || data.getData()==null ||
                (code==CREATE && snapshot==null)){picking=false;return true;}
        Uri file=data.getData();
        if(!"content".equals(file.getScheme())){done(null,"Unsupported file location.");return true;}
        new Thread(()->{
            try{
                if(code==OPEN){
                    JSONObject values=read(host,file,pad);
                    host.runOnUiThread(()->done(values,"Imported. Save to apply or cancel to discard."));
                }else{
                    exportFile(host,file,pad,snapshot);
                    host.runOnUiThread(()->{
                        if(host.isFinishing() || host.isDestroyed())return;
                        done(null,"File saved.");
                        Intent send=new Intent(Intent.ACTION_SEND).setType("application/octet-stream")
                            .putExtra(Intent.EXTRA_STREAM,file).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        send.setClipData(ClipData.newRawUri("DivaMix+ profile",file));
                        try{host.startActivity(Intent.createChooser(send,pad?"Share controls":"Share settings"));}
                        catch(RuntimeException e){done(null,"Saved. Share from your file manager.");}
                    });
                }
            }catch(Exception e){
                host.runOnUiThread(()->done(null,code==OPEN?"Invalid ."+kind(pad)+" file. No changes made.":"Could not save this file."));
            }
        },"profile-io").start();
        return true;
    }
    private void done(JSONObject values,String message){
        picking=false;pending=null;
        if(!host.isFinishing() && !host.isDestroyed())
            view.evaluateJavascript("profileResult("+(values==null?"null":values.toString())+","+JSONObject.quote(message)+")",null);
    }
}

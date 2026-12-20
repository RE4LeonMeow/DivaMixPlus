package org.megamix.launcher;

import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.system.Os;
import java.io.*;
import java.nio.file.*;
import java.util.zip.*;
import org.json.*;
import java.util.Enumeration;

/** Local AdrenoTools ZIP and a separate, pinned driver catalog. Never load code from mods. */
final class DriverPack {
    private static File home(Context c){return new File(c.getFilesDir(),"gpu-driver");}
    private static File library(Context c){return new File(home(c),"driver.so");}
    static boolean installed(Context c){return library(c).isFile();}
    private static void copy(InputStream in,OutputStream out,long limit) throws IOException {
        byte[] buf=new byte[65536];
        for(int n;(n=in.read(buf))!=-1;){
            if((limit-=n)<0)throw new IOException("Driver ZIP exceeds the size limit.");
            out.write(buf,0,n);
        }
    }
    static String install(Context c,Uri uri) throws Exception {
        File dir=home(c);
        Files.createDirectories(dir.toPath());
        File zip=new File(dir,"input.tmp"),temp=new File(dir,"driver.tmp");
        try {
            Files.deleteIfExists(temp.toPath());
            try(InputStream in=c.getContentResolver().openInputStream(uri);
                OutputStream out=new FileOutputStream(zip)){
                if(in==null)throw new IOException("Cannot open the selected ZIP.");
                copy(in,out,128L<<20);
            }
            try(ZipFile archive=new ZipFile(zip)){
                ZipEntry meta=archive.getEntry("meta.json");
                if(meta==null)throw new IOException("Choose an AdrenoTools ZIP with meta.json.");
                ByteArrayOutputStream text=new ByteArrayOutputStream();
                try(InputStream in=archive.getInputStream(meta)){copy(in,text,65536);}
                JSONObject data=new JSONObject(text.toString("UTF-8"));
                if(data.optInt("minApi",0)>Build.VERSION.SDK_INT)throw new IOException("This driver needs a newer Android version.");
                String name=data.optString("libraryName","");
                if(!name.matches("[a-zA-Z0-9._-]{1,120}\\.so"))throw new IOException("Invalid Vulkan library name.");
                ZipEntry driver=archive.getEntry(name);
                if(driver==null || driver.isDirectory())throw new IOException("Missing Vulkan library.");
                try(InputStream in=archive.getInputStream(driver);OutputStream out=new FileOutputStream(temp)){
                    if(!temp.setReadOnly())throw new IOException("Cannot secure the driver file.");
                    copy(in,out,192L<<20);
                }
                try(DataInputStream in=new DataInputStream(new FileInputStream(temp))){
                    if(in.readInt()!=0x7f454c46 || in.readUnsignedShort()!=0x0201 ||
                        in.skipBytes(10)!=10 || in.readInt()!=0x0300b700)
                        throw new IOException("Expected an arm64 Android shared library.");
                }
                Files.move(temp.toPath(),library(c).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                c.getSharedPreferences("driver-info",0).edit().putBoolean("mali",
                    name.equalsIgnoreCase("libvulkan_malisx2.so") ||
                    data.optString("name").toLowerCase(java.util.Locale.ROOT).contains("malisx2")).commit();
                return data.optString("name","Local driver");
            }
        } finally {zip.delete();temp.delete();}
    }
    private static volatile File selected;
    private static volatile String selectedName;
    private static volatile boolean automatic;
    private static File marker(Context c){return new File(home(c),"auto-pending");}
    static void prepare(Context c,int choice){
        selected=null;
        if(choice==0)return;
        try{
            GpuChoice.detect();
            automatic=choice<0;
            int id=automatic?GpuChoice.auto(GpuChoice.adreno()):choice;
            PlaytestLog.event(c,"System GPU "+GpuChoice.gpu+", driver choice "+choice+", candidate "+id);
            if(id==0)return;
            if(id==1){
                boolean mali=c.getSharedPreferences("driver-info",0).getBoolean("mali",false);
                if(installed(c) && (mali?GpuChoice.mali():GpuChoice.adreno()>0)){
                    selectedName=mali?"Imported MaliSX2":"Imported Adreno";
                    selected=library(c);
                }else PlaytestLog.event(c,"Imported driver unavailable for this GPU. Using System.");
                return;
            }
            JSONObject row=GpuChoice.find(c,id);
            if(row==null||GpuChoice.adreno()==0){
                PlaytestLog.event(c,"Bundled driver unavailable on this device. Using System.");return;
            }
            if(automatic && marker(c).exists()){
                PlaytestLog.event(c,"Previous automatic driver startup incomplete. Using System.");return;
            }
            File root=home(c);
            Files.createDirectories(root.toPath());
            File dest=new File(root,row.getString("sha"));
            String main=row.getString("library");
            if(!dest.isDirectory()){
                File tmp=new File(root,"bundle-tmp"),zip=new File(root,"bundle.zip");
                PreparedGame.remove(tmp);
                Files.createDirectory(tmp.toPath());
                try{
                    try(InputStream in=c.getAssets().open("drivers/"+id+".zip");OutputStream out=new FileOutputStream(zip)){
                        copy(in,out,128L<<20);
                    }
                    try(ZipFile archive=new ZipFile(zip)){
                        Enumeration<? extends ZipEntry> entries=archive.entries();
                        while(entries.hasMoreElements()){
                            ZipEntry entry=entries.nextElement();
                            String name=entry.getName();
                            if(name.equals("meta.json"))continue;
                            if(!name.matches("[a-zA-Z0-9._-]{1,120}\\.so"))throw new IOException();
                            File target=new File(tmp,name);
                            try(InputStream in=archive.getInputStream(entry);OutputStream out=new FileOutputStream(target)){
                                if(!target.setReadOnly())throw new IOException();
                                copy(in,out,192L<<20);
                            }
                        }
                    }
                    if(!new File(tmp,main).isFile())throw new IOException();
                    Files.move(tmp.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE);
                }finally{zip.delete();PreparedGame.remove(tmp);}
            }
            selectedName=row.getString("name");
            selected=new File(dest,main);
        }catch(Exception e){PlaytestLog.event(c,"Driver setup failed. Using System. "+e.getClass().getSimpleName());}
    }
    static void apply(Context c) throws android.system.ErrnoException {
        Os.unsetenv("DM_VK_DRIVER");
        Os.unsetenv("DIVAMIX_DRIVER_DIR");
        Os.unsetenv("DIVAMIX_DRIVER_PENDING");
        File f=selected;
        if(f==null || !f.isFile())return;
        if(automatic){
            try{
                if(!marker(c).createNewFile())return;
                Os.setenv("DIVAMIX_DRIVER_PENDING",marker(c).getAbsolutePath(),true);
            }catch(IOException e){return;}
        }
        Os.setenv("DIVAMIX_DRIVER_DIR",f.getParent()+"/",true);
        Os.setenv("DM_VK_DRIVER",f.getName(),true);
        PlaytestLog.event(c,"Requested "+selectedName+(automatic?" (Auto)":""));
    }
    static void retry(Context c){marker(c).delete();}
}

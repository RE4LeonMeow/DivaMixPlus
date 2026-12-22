package org.megamix.launcher;

import android.content.res.AssetManager;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;

final class Branding {
    // Public, versioned checks for the packaged launcher only. No user storage.
    static final String[][] ASSETS={
        {"logoname.png","f32bfc9aaf45cc115e6dad6cd2d73fbd1f1f58bc18e2c42cc78442520206c33c"},
        {"caution.png","2c188da516eaf0f9762877f98864cbfff144720193f3a4705f4f9a91437d59d5"},
        {"desktop.js","81d1f1fc2b06502883d8599c2cfd3c5cab2955e16241c92d8e3bf32b97885058"},
        {"index.html","94fac4828b07ff27abc6b461212cc8c297e5453c68736b54620168c21e320e48"},
        {"desktop.css","951e7ce6f78da7c67ddd38768fd465cd3bead03695c36502b042034c3d172f4d"},
    };
    static final String LINKS="fcd48be006ee6c0d1fdbe17472a868f332a1904b4349c44acddc298a02a24f2f";
    private static String hex(byte[] bytes){
        StringBuilder out=new StringBuilder(64);
        for(byte b:bytes)out.append(Integer.toHexString((b&255)+256).substring(1));
        return out.toString();
    }
    static boolean validLinks(String[] links){
        try{return LINKS.equals(hex(MessageDigest.getInstance("SHA-256").digest(
            String.join("|",links).getBytes(StandardCharsets.UTF_8))));}
        catch(NoSuchAlgorithmException e){return false;}
    }
    static String check(AssetManager assets,String[] links){
        final String mismatch="Nice try fucker";
        if(!validLinks(links))return mismatch;
        try{
            MessageDigest sha=MessageDigest.getInstance("SHA-256");
            byte[] buf=new byte[32768];
            for(String[] pair:ASSETS){
                try(InputStream input=assets.open(pair[0])){
                    for(int n;(n=input.read(buf))!=-1;)sha.update(buf,0,n);
                }
                if(!pair[1].equals(hex(sha.digest())))return mismatch;
            }
            return null;
        }catch(FileNotFoundException missing){return mismatch;}
        catch(IOException|NoSuchAlgorithmException error){return "Cannot read the launcher files. Please restart DivaMix+.";}
    }
}

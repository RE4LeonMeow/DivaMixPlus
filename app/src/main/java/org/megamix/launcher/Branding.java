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
        {"desktop.js","34ba0ba21279667a2c27c8a5488b3725826d1c588f2380d93041f04fc23d947f"},
        {"index.html","9af8938e52c2515d70de8fd32064d388d9dd01060a768a9d530435b3176655a0"},
        {"desktop.css","b06ac3ae279b96236c6b7aef10e815f17ac6e9ae701757988cb26a5b2c92b660"},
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

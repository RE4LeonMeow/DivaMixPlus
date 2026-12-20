package org.megamix.launcher;

import android.media.*;
import java.io.*;
import java.nio.*;
import java.nio.file.*;

/** Stream the IVF variant of CRI USM from UsmSupport.cpp into Android's
 * WebM muxer for decoding by SongAvc. Only AVC MP4 reaches the game.
 * The Ogg chart soundtrack stays separate. */
final class SongVideo {
    static void convert(File input,File out) throws IOException {
        File tmp=new File(out.getPath()+".part");
        try {
            mux(input,tmp);
            MediaExtractor probe=new MediaExtractor();
            try {
                probe.setDataSource(tmp.getPath());
                if(probe.getTrackCount()!=1 || !MediaFormat.MIMETYPE_VIDEO_VP9.equals(
                    probe.getTrackFormat(0).getString(MediaFormat.KEY_MIME)))throw new IOException("Missing VP9 track.");
            } finally {probe.release();}
            Files.move(tmp.toPath(),out.toPath(),StandardCopyOption.REPLACE_EXISTING);
        } catch(RuntimeException e){throw new IOException("This device could not prepare the custom video.",e);}
        finally {Files.deleteIfExists(tmp.toPath());}
    }
    private static void mux(File input,File out) throws IOException {
        try(RandomAccessFile f=new RandomAccessFile(input,"r")){
            MediaMuxer mux=new MediaMuxer(out.getPath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM);
            try{
                long pos=0,rate=0,scale=0,previous=-1;
                int track=-1;
                byte[] h=new byte[32],frame=new byte[4<<20];
                ByteBuffer big=ByteBuffer.wrap(h).order(ByteOrder.BIG_ENDIAN);
                ByteBuffer le=ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
                ByteBuffer data=ByteBuffer.wrap(frame);
                MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
                while(pos+32<=f.length()){
                    f.seek(pos);f.readFully(h);
                    int tag=big.getInt(0),len=big.getInt(4),skip=h[9]&255,pad=big.getShort(10)&65535;
                    if(len<24 || pos+8L+len>f.length())throw new IOException("Invalid USM packet size.");
                    long start=pos+8+skip;pos+=8L+len;
                    if(tag!=0x40534656 || (h[15]&3)!=0 || h[12]!=0)continue;
                    long end=pos-pad;
                    if(skip<24 || start>end)throw new IOException("Invalid USM video data.");
                    f.seek(start);
                    if(track<0){
                        f.readFully(h);
                        if(big.getInt(0)!=0x444b4946 || big.getInt(8)!=0x56503930 || le.getShort(6)!=32)
                            throw new IOException("Only VP9 IVF movies in USM are currently supported.");
                        int w=le.getShort(12)&65535,height=le.getShort(14)&65535;
                        rate=le.getInt(16);scale=le.getInt(20);
                        if(rate<=0 || scale<=0 || w<1 || height<1 || w>4096 || height>2160)
                            throw new IOException("Unsupported USM movie dimensions or timing.");
                        MediaFormat format=MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_VP9,w,height);
                        track=mux.addTrack(format);mux.start();
                    }
                    while(f.getFilePointer()<end){
                        SongJob.checkCancelled();
                        f.readFully(h,0,12);
                        int n=le.getInt(0);
                        long pts=le.getLong(4);
                        if(n<1 || n>frame.length || n>end-f.getFilePointer() || pts<0 ||
                            pts>Long.MAX_VALUE/1000000/scale)throw new IOException("Invalid IVF frame.");
                        long us=pts*1000000*scale/rate;
                        if(us<=previous)throw new IOException("Invalid movie timestamp.");
                        f.readFully(frame,0,n);
                        int flags=(frame[0]&12)==0?MediaCodec.BUFFER_FLAG_KEY_FRAME:0;
                        info.set(0,n,us,flags);data.clear();mux.writeSampleData(track,data,info);
                        previous=us;
                    }
                }
                if(previous<0)throw new IOException("No video frames in USM.");
                mux.stop();
            }finally{mux.release();}
        }
    }
}

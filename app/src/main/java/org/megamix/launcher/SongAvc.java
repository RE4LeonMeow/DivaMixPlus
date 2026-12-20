package org.megamix.launcher;

import android.media.*;
import android.view.Surface;
import java.io.*;
import java.nio.ByteBuffer;

/** On-device one-time transcode of VP9 WebM to a video-only AVC MP4.
 * Frames travel between the codecs on a Surface, without a CPU color conversion. */
final class SongAvc {
    interface Progress {void update(int percent);}
    static void convert(File source,File target,Progress progress) throws IOException {
        MediaExtractor input=new MediaExtractor();
        MediaCodec decoder=null,encoder=null;
        Surface surface=null;
        MediaMuxer mux=null;
        try {
            input.setDataSource(source.getPath());
            input.selectTrack(0);
            MediaFormat track=input.getTrackFormat(0);
            int w=track.getInteger(MediaFormat.KEY_WIDTH),h=track.getInteger(MediaFormat.KEY_HEIGHT);
            long duration=track.containsKey(MediaFormat.KEY_DURATION)?track.getLong(MediaFormat.KEY_DURATION):0;
            MediaFormat format=MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC,w,h);
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            format.setInteger(MediaFormat.KEY_BIT_RATE,w*h>1280*720?6000000:3500000);
            format.setInteger(MediaFormat.KEY_FRAME_RATE,track.containsKey(MediaFormat.KEY_FRAME_RATE)
                ?Math.min(60,Math.max(1,track.getInteger(MediaFormat.KEY_FRAME_RATE))):30);
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1);
            format.setInteger(MediaFormat.KEY_MAX_B_FRAMES,0);
            encoder=MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
            encoder.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
            surface=encoder.createInputSurface();
            encoder.start();
            decoder=MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_VP9);
            track.setInteger(MediaFormat.KEY_ALLOW_FRAME_DROP,0);
            decoder.configure(track,surface,null,0);
            decoder.start();
            mux=new MediaMuxer(target.getPath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            boolean inDone=false,decoded=false;
            int dest=-1,frames=0,last=-1,submitted=0;
            long active=System.nanoTime();
            for(;;){
                SongJob.checkCancelled();
                if(System.nanoTime()-active>30000000000L)throw new IOException("Video conversion timed out.");
                if(!inDone){
                    int id=decoder.dequeueInputBuffer(1000);
                    if(id>=0){
                        ByteBuffer data=decoder.getInputBuffer(id);
                        int bytes=input.readSampleData(data,0);
                        if(bytes<0){
                            decoder.queueInputBuffer(id,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone=true;
                        }else{
                            decoder.queueInputBuffer(id,0,bytes,input.getSampleTime(),0);
                            submitted++;input.advance();
                        }
                        active=System.nanoTime();
                    }
                }
                if(!decoded){
                    int id=decoder.dequeueOutputBuffer(info,1000);
                    if(id>=0){
                        boolean eof=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
                        if(info.size>0)decoder.releaseOutputBuffer(id,info.presentationTimeUs*1000L);
                        else decoder.releaseOutputBuffer(id,false);
                        if(eof){encoder.signalEndOfInputStream();decoded=true;}
                        active=System.nanoTime();
                    }
                }
                int id=encoder.dequeueOutputBuffer(info,decoded?10000:1000);
                if(id==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                    dest=mux.addTrack(encoder.getOutputFormat());
                    mux.start();
                }else if(id>=0){
                    if(info.size>0 && (info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                        mux.writeSampleData(dest,encoder.getOutputBuffer(id),info);frames++;
                        int percent=duration>0?(int)Math.min(99,info.presentationTimeUs*100/duration):0;
                        if(percent!=last){progress.update(percent);last=percent;}
                    }
                    encoder.releaseOutputBuffer(id,false);
                    active=System.nanoTime();
                    if((info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0)break;
                }
            }
            if(frames==0 || frames!=submitted)throw new IOException("Incomplete video conversion.");
            mux.stop();progress.update(100);
        } finally {
            if(decoder!=null)decoder.release();
            if(encoder!=null)encoder.release();
            if(surface!=null)surface.release();
            if(mux!=null)mux.release();
            input.release();
        }
    }
}

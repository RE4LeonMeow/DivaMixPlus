package org.megamix.launcher;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.GZIPInputStream;

/** Combine classic 3D song databases in a disposable overlay. Keep stock rows
 * and every unmodified payload at its original offset. Only appended rows
 * refer to relocated extension strings, lists and metadata. */
final class StageLibrary {
    private final File base,pack,out;
    private static final int CAP=24<<20;
    private static final ByteOrder LE=ByteOrder.LITTLE_ENDIAN;
    private int stockUids;
    private final Map<Integer,Integer> uids=new HashMap<>();
    private StageLibrary(File rom,File layer,File overlay){
        base=new File(rom,"rom_switch/rom");pack=new File(layer,"rom");out=new File(overlay,"rom_switch/rom");
    }
    static boolean has(File root){return new File(root,"rom/mod_pv_field.txt").isFile();}
    static void merge(SongLibrary songs,File rom)throws IOException{
        File layer=null;
        for(SongLibrary.Song song:songs.songs.values())if(has(song.root)){
            if(layer!=null&&!layer.equals(song.root))throw new IOException("Enable one 3D stage pack at a time.");
            layer=song.root;
        }
        if(layer==null)return;
        StageLibrary lib=new StageLibrary(rom,layer,songs.root);
        lib.fields();
        if(lib.extra("pv_weight_db.txt").isFile())lib.append("pv_weight_db.txt");
        if(lib.extra("auth_3d/auth_3d_db.bin").isFile())lib.auth();
        if(lib.extra("stage_data.bin").isFile())lib.stages();
        if(lib.extra("objset/obj_db.bin").isFile())lib.objects();
        if(lib.extra("objset/tex_db.bin").isFile())lib.textures();
        if(lib.extra("rob/mot_db.farc").isFile())lib.motion();
        for(String kind:new String[]{"spr","aet"}){
            String name="2d/"+kind+"_db.bin";
            if(lib.extra(name).isFile()){
                lib.anim(name,kind.equals("aet"),songs,false);
                File localized=new File(songs.root,"rom_switch_en/rom/"+name);
                if(localized.isFile() || new File(rom,"rom_switch_en/rom/"+name).isFile())
                    lib.anim(name,kind.equals("aet"),songs,true);
            }
        }
    }
    private File extra(String path){
        File f=new File(pack,path);
        return new File(f.getParentFile(),"mod_"+f.getName());
    }
    private static IOException bad(){return new IOException("Incompatible 3D stage table. Disable the pack or use a classic song pack.");}
    private static void require(boolean valid)throws IOException{if(!valid)throw bad();}
    private void append(String path)throws IOException{
        String stock=SongLibrary.read(new File(base,path)),more=SongLibrary.read(extra(path));
        SongLibrary.write(new File(out,path),(stock+"\n"+more+"\n").getBytes(StandardCharsets.UTF_8));
    }
    private void fields()throws IOException{
        String path="pv_field.txt",authPath="auth_3d/auth_3d_db.bin";
        if(!extra(authPath).isFile()){append(path);return;}
        Set<String> names=new HashSet<>();
        Pattern uid=Pattern.compile("(?m)^uid\\.\\d+\\.value=(?:A )?([^\\r\\n]+)");
        for(File f:new File[]{new File(base,authPath),extra(authPath)}){
            Matcher row=uid.matcher(SongLibrary.read(f));
            while(row.find())names.add(row.group(1).trim());
        }
        // Some fields request a transition from loop A to C without a
        // corresponding clip. Use the actual destination loop when present.
        Matcher ref=Pattern.compile("(?m)(\\.auth_3d_list\\.\\d+=)(STGPV\\d+\\w*_LOOP_)([ABC])([ABC])$").matcher(SongLibrary.read(extra(path)));
        StringBuffer result=new StringBuffer();
        while(ref.find()){
            String fallback=ref.group(2)+ref.group(4);
            if(!names.contains(ref.group(2)+ref.group(3)+ref.group(4))&&names.contains(fallback))
                ref.appendReplacement(result,Matcher.quoteReplacement(ref.group(1)+fallback));
        }
        ref.appendTail(result);
        String stock=SongLibrary.read(new File(base,path));
        TreeMap<Integer,String> sections=new TreeMap<>();
        parseSections(stock,sections);
        parseSections(result,sections);
        StringBuilder fields=new StringBuilder(stock.length()+result.length()+256);
        for(String section:sections.values())fields.append(section).append('\n');
        SongLibrary.write(new File(out,path),fields.toString().getBytes(StandardCharsets.UTF_8));
    }
    private static void parseSections(CharSequence data,Map<Integer,String> sections)throws IOException{
        Matcher lines=Pattern.compile("(?m)^pv_(\\d+)\\.").matcher(data);
        int start=0,number=-1;
        while(lines.find()){
            int id=Integer.parseInt(lines.group(1));
            if(id==number)continue;
            if(number!=-1){
                require(sections.put(number,data.subSequence(start,lines.start()).toString())==null);
                start=lines.start();
            }
            number=id;
        }
        require(number!=-1 && sections.put(number,data.subSequence(start,data.length()).toString())==null);
    }
    private void auth()throws IOException{
        String path="auth_3d/auth_3d_db.bin";
        String stock=SongLibrary.read(new File(base,path)),more=SongLibrary.read(extra(path));
        stockUids=length(stock,"uid");
        StringBuilder text=new StringBuilder(stock.length()+more.length());
        for(String row:stock.split("\\r?\\n"))if(!row.matches("(category|uid)\\.(length|max)=.*"))text.append(row).append('\n');
        for(String key:new String[]{"category","uid"}){
            int n=length(stock,key),extra=length(more,key);
            require(n+extra<100000);
            Matcher rows=Pattern.compile("(?m)^"+key+"\\.(\\d+)\\.(\\w+)=(.*)$").matcher(more);
            Set<Integer> values=new HashSet<>();
            while(rows.find()){
                int index=Integer.parseInt(rows.group(1)),target=n+index;
                require(index<extra);
                String field=rows.group(2);
                if(field.equals("org_uid")){
                    require(uids.put(Integer.parseInt(rows.group(3).trim()),target)==null);continue;
                }
                if(field.equals("value"))values.add(index);
                text.append(key).append('.').append(target).append('.').append(field).append('=').append(rows.group(3)).append('\n');
            }
            require(values.size()==extra);
            text.append(key).append(".length=").append(n+extra).append('\n');
        }
        // A3DA stores category and UID sections contiguously, in lexical key order.
        StringBuilder auth=new StringBuilder(text.length());
        ArrayList<String> body=new ArrayList<>();
        for(String row:text.toString().split("\\r?\\n")){
            if(row.startsWith("#"))auth.append(row).append('\n');
            else if(!row.trim().isEmpty())body.add(row);
        }
        Collections.sort(body);
        for(String row:body)auth.append(row).append('\n');
        SongLibrary.write(new File(out,path),auth.toString().getBytes(StandardCharsets.UTF_8));
    }
    private static int length(String source,String key)throws IOException{
        Matcher m=Pattern.compile("(?m)^"+key+"\\.length=(\\d{1,6})").matcher(source);
        require(m.find());return Integer.parseInt(m.group(1));
    }
    private static byte[] read(File f)throws IOException{
        require(f.length()>=16&&f.length()<CAP);
        return Files.readAllBytes(f.toPath());
    }
    static int align(int n){return (n+15)&~15;}
    static int count(ByteBuffer b,int offset)throws IOException{
        int n=b.getInt(offset);require(n>=0 && n<=200000);return n;
    }
    static int table(ByteBuffer b,int offset,int n,int stride)throws IOException{
        int p=b.getInt(offset);require(p>=0 && p<=b.limit()-n*stride && (n==0||p>=8));return p;
    }
    static void block(ByteBuffer dst,ByteBuffer src,int p,int size){dst.put(src.array(),p,size);}
    private static final class Merge {
        final ByteBuffer a,b,d;
        final int off;
        Merge(byte[] original,byte[] extension,int additional)throws IOException{
            a=ByteBuffer.wrap(original).order(LE);b=ByteBuffer.wrap(extension).order(LE);
            off=align(original.length);
            int size=align(off+extension.length)+additional;
            require(size>0&&size<CAP);
            d=ByteBuffer.allocate(size).order(LE);d.put(original).position(off);d.put(extension).position(align(d.position()));
        }
        int ptr(int value)throws IOException{
            if(value==0)return 0;
            require(value>0 && value<b.capacity());return value+off;
        }
        void rows(int countPos,int tablePos,int stride,int... pointers)throws IOException{
            int n=count(a,countPos),m=count(b,countPos);
            int pa=table(a,tablePos,n,stride),pb=table(b,tablePos,m,stride);
            d.putInt(countPos,n+m).putInt(tablePos,d.position());
            block(d,a,pa,n*stride);
            for(int i=0;i<m;i++){
                int pos=d.position(),src=pb+i*stride;
                block(d,b,src,stride);
                for(int p:pointers)d.putInt(pos+p,ptr(b.getInt(src+p)));
            }
            d.position(align(d.position()));
        }
        byte[] finish(){return Arrays.copyOf(d.array(),d.position());}
    }
    private Merge pair(String path)throws IOException{
        return new Merge(read(new File(base,path)),read(extra(path)),4<<20);
    }
    private void textures()throws IOException{
        String path="objset/tex_db.bin";Merge m=pair(path);
        m.rows(0,4,8,4);SongLibrary.write(new File(out,path),m.finish());
    }
    private void objects()throws IOException{
        String path="objset/obj_db.bin";Merge m=pair(path);
        m.rows(0,8,36,0,8,12,16);m.rows(12,16,8,4);
        m.d.putInt(4,Math.max(m.a.getInt(4),m.b.getInt(4)));
        SongLibrary.write(new File(out,path),m.finish());
    }
    private void stages()throws IOException{
        String path="stage_data.bin";Merge m=pair(path);
        int n=count(m.a,0),k=count(m.b,0);
        require(n+k<4096);
        m.rows(0,4,112,0,4,64,76,80);
        // Parallel effect, auth count and auth list arrays use the same stage count.
        for(int p:new int[]{8,12,16}){
            int stride=p==8?96:p==12?4:8;
            m.d.putInt(0,n);
            if(p==16)m.rows(0,p,stride,4);else m.rows(0,p,stride);
        }
        for(int i=n;i<n+k;i++){
            // The Switch table indexes auth lists by row. PC packs use
            // standalone stage IDs, while pv_field resolves stages by name.
            m.d.putInt(m.d.getInt(16)+8*i,i);
            int length=m.d.getInt(m.d.getInt(12)+4*i);
            int list=m.d.getInt(m.d.getInt(16)+8*i+4);
            require(length>=0&&length<=4096&&(length==0||list>=m.off&&list+4*length<=m.off+m.b.limit()));
            for(int j=0;j<length;j++){
                int at=list+j*4,uid=m.d.getInt(at);
                if(uid>=0){require(uids.containsKey(uid)||uid<stockUids);m.d.putInt(at,uids.getOrDefault(uid,uid));}
            }
        }
        SongLibrary.write(new File(out,path),m.finish());
    }

    private void anim(String name,boolean aet,SongLibrary songs,boolean localized)throws IOException{
        File stock=localized?new File(base.getParentFile().getParentFile(),"rom_switch_en/rom/"+name):new File(base,name);
        File dest=localized?new File(out.getParentFile().getParentFile(),"rom_switch_en/rom/"+name):new File(out,name);
        Merge m=new Merge(read(dest.exists()?dest:stock),read(extra(name)),4<<20);
        int stride=aet?20:16,n=count(m.a,0),k=count(m.b,0);
        int as=table(m.a,4,n,stride),bs=table(m.b,4,k,stride);
        int ai=count(m.a,8),bi=count(m.b,8);
        int ab=table(m.a,12,ai,12),bb=table(m.b,12,bi,12);
        Map<Integer,Integer> positions=new HashMap<>();
        m.d.putInt(4,m.d.position());block(m.d,m.a,as,n*stride);
        for(int i=0;i<k;i++){
            int pos=bs+i*stride,ptr=m.b.getInt(pos+4);
            require(ptr>=0&&ptr<m.b.limit());
            int end=ptr;while(end<m.b.limit()&&m.b.get(end)!=0&&end-ptr<128)end++;
            String label=new String(m.b.array(),ptr,end-ptr,StandardCharsets.US_ASCII);
            Matcher pv=Pattern.compile("(?:AET|SPR)_GAM_PV([0-9]{3})").matcher(label);
            if(!pv.matches() || !songs.songs.containsKey(Integer.parseInt(pv.group(1))))continue;
            int destPos=m.d.position(),index=n+positions.size();require(index<4096);
            positions.put(i,index);
            block(m.d,m.b,pos,stride);
            m.d.putInt(destPos+4,m.ptr(ptr)).putInt(destPos+8,m.ptr(m.b.getInt(pos+8))).putInt(destPos+12,index);
        }
        m.d.putInt(0,n+positions.size());m.d.position(align(m.d.position()));
        m.d.putInt(12,m.d.position());block(m.d,m.a,ab,ai*12);
        for(int j=0;j<bi;j++){
            int p=bb+12*j,packed=m.b.getInt(p+8);
            Integer index=positions.get((packed>>>16)&4095);
            if(index==null)continue;
            m.d.putInt(m.b.getInt(p)).putInt(m.ptr(m.b.getInt(p+4))).putInt((packed&0xf000ffff)|(index<<16));ai++;
        }
        m.d.putInt(8,ai);SongLibrary.write(dest,m.finish());
    }
    private static byte[] motData(File file)throws IOException{
        byte[] raw=read(file);
        ByteBuffer b=ByteBuffer.wrap(raw);
        require(raw.length>=32 && new String(raw,12,11,StandardCharsets.US_ASCII).equals("mot_db.bin\0"));
        int type=b.getInt(),offset=b.getInt(23),bytes=b.getInt(27);
        require(offset>=31&&bytes>0&&offset<=raw.length-bytes);
        if(type==0x46417263)return Arrays.copyOfRange(raw,offset,offset+bytes);
        require(type==0x46417243&&offset>=35);
        int size=b.getInt(31);require(size>0&&size<4<<20);
        byte[] data=new byte[size];
        try(DataInputStream in=new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(raw,offset,bytes)))){
            in.readFully(data);require(in.read()==-1);
        }
        return data;
    }
    private void motion()throws IOException{
        String path="rob/mot_db.farc";
        Merge m=new Merge(motData(new File(base,path)),motData(extra(path)),2<<20);
        require(m.a.getInt(0)==1&&m.b.getInt(0)==1&&m.a.getInt(20)==m.b.getInt(20));
        int n=count(m.a,12),k=count(m.b,12);
        require(n+k<4096);
        m.rows(12,4,16,0,4,12);
        m.d.put(new byte[16]); // Null motion-set sentinel before the ID array.
        m.d.putInt(12,n);m.rows(12,8,4);
        for(int i=0;i<k;i++){
            int set=m.d.getInt(4)+(n+i)*16;
            int ptr=m.d.getInt(set+4),num=count(m.d,set+8);
            require(num==0||ptr>=m.off&&ptr<=m.off+m.b.limit()-4*num);
            for(int j=0;j<num;j++){int at=ptr+j*4;m.d.putInt(at,m.ptr(m.d.getInt(at)));}
        }
        byte[] data=m.finish();
        ByteBuffer output=ByteBuffer.allocate(32+data.length);
        output.putInt(0x46417263).putInt(23).putInt(16).put("mot_db.bin\0".getBytes(StandardCharsets.US_ASCII));
        output.putInt(32).putInt(data.length).put((byte)0x78).put(data);
        SongLibrary.write(new File(out,path),output.array());
    }
}

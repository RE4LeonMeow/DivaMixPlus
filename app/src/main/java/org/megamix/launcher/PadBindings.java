package org.megamix.launcher;

/** Index by physical position, encode the Switch target as a hex digit. */
final class PadBindings {
    static final String DEFAULT="0123456789abcdef000";
    static final String[] TARGET={"A","B","X","Y","L stick","R stick","L","R","ZL","ZR","+","−","Left","Up","Right","Down"};
    static final String[] SOURCE={"B","A","Y","X","L3","R3","L1","R1","L2","R2","Start","Select","Left","Up","Right","Down"};
    static boolean valid(String value){return value!=null && value.matches("[0-9a-fx]{16}[01]{3}");}
    static String label(String map,int target){
        StringBuilder text=new StringBuilder();
        for(int i=0;i<16;i++)if(map.charAt(i)==Character.forDigit(target,16)){
            if(text.length()>0)text.append(" / ");
            text.append(SOURCE[i]);
        }
        return text.length()==0?"None":text.toString();
    }
    static String bind(String map,int target,int source){
        if(!valid(map)||target<0||target>=16||source< -1||source>=16)throw new IllegalArgumentException();
        char[] result=map.toCharArray();
        char key=Character.forDigit(target,16);
        for(int i=0;i<16;i++)if(result[i]==key)result[i]='x';
        if(source>=0)result[source]=key;
        return new String(result);
    }
    static int targets(String map,int physical){
        int mask=0;
        for(int i=0;i<16;i++)if((physical&(1<<i))!=0){
            int target=Character.digit(map.charAt(i),16);
            if(target>=0)mask|=1<<target;
        }
        return mask;
    }
    // A held hat/trigger must return to neutral before it can bind again.
    static int axes(float left,float right,float x,float y){
        return (left>.5f?256:0)|(right>.5f?512:0)|(x<-.5f?4096:0)|(y<-.5f?8192:0)
            |(x>.5f?16384:0)|(y>.5f?32768:0);
    }
}

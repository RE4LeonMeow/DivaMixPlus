// Called from the controller input thread under g_slot_mu. Touch and the
// native pause menu keep their original inputs, including the menu key.
static char diva_pad[DM_PLAYERS][20];
static void diva_pad_attach(int player,const char *descriptor){
    char name[96];
    snprintf(name,sizeof name,"DIVAMIX_PAD_%.63s",descriptor);
    const char *map=getenv(name);
    if(!map)map=getenv("DIVAMIX_PAD_ALL");
    diva_pad[player][0]=0;
    if(map && strlen(map)==19)memcpy(diva_pad[player],map,20);
}
static uint64_t diva_remap(int player,uint64_t bits,int labels,int32_t *lx,int32_t *ly,int32_t *rx,int32_t *ry){
    const char *map=diva_pad[player];
    if(!*map || !strcmp(map,"0123456789abcdef000"))return bits;
    uint64_t out=bits&~UINT64_C(65535);
    for(int i=0;i<16;i++)if(bits&(1ull<<i)){
        char c=map[labels && i<4?(i^1):i];
        int n=c>='0'&&c<='9'?c-'0':c>='a'&&c<='f'?10+c-'a':-1;
        if(n>=0)out|=1ull<<n;
    }
    if(map[16]=='1'){
        int32_t x=*lx,y=*ly;*lx=*rx;*ly=*ry;*rx=x;*ry=y;
    }
    if(map[17]=='1')*ly=-*ly;
    if(map[18]=='1')*ry=-*ry;
    return out;
}

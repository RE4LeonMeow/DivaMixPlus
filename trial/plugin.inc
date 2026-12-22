/* DivaMix+ US 1.0.6 Android integration. Address and feature references:
 * lsmsmx/MikuMikuSwitchPlugin 83e344a, patches.hpp, FTRestoration.cpp,
 * ResScalerUI.cpp and PostProcessUI.cpp. See README and third-party notice.
 * Compiled in loader.c. No files are modified. */
#include <jni.h>
#include <stdatomic.h>
#include <stdint.h>
enum {D_SCALE,D_TONE,D_EXP,D_GAMMA,D_SAT,D_PSE,D_SHADOW,D_REFLECT,D_SUB,D_EDGE,D_MIN,
      D_AA,D_FILTER,D_SSS,D_TAA,D_NOREF,D_NOSHADOW,D_NOSELF,D_NODOF,D_REFRES,D_REFRRES,
      D_LOGOS,D_LYRICS,D_JP,D_NOMV,D_HANDS,D_CHALLENGE,D_DIM,D_DIFFICULTY,D_SHADOW_MAP,D_FT_UI,D_FT_LIGHT,D_FT_FULL,D_SSAA,D_COUNT};
static _Atomic int diva_options[D_COUNT];
static uint8_t *diva_main;
static int diva_valid;
#define DOPT(k) atomic_load_explicit(&diva_options[k],memory_order_relaxed)
JNIEXPORT void JNICALL Java_org_megamix_launcher_PluginSettings_configure(
        JNIEnv *env,jclass klass,jintArray settings) {
    (void)klass;
    if((*env)->GetArrayLength(env,settings)!=D_COUNT)return;
    jint data[D_COUNT];
    (*env)->GetIntArrayRegion(env,settings,0,D_COUNT,data);
    for(int i=0;i<D_COUNT;i++)atomic_store(&diva_options[i],data[i]);
}
float diva_screen_dim(void) {
    int v=DOPT(D_DIM);
    return v>0 && v<=85 ? v*.01f : 0;
}
static uint32_t diva_word(const uint8_t *p) { uint32_t v; memcpy(&v,p,4); return v; }
typedef struct { uint32_t offset,before,after; } diva_edit;
static void diva_group(module_t *m,const char *label,const diva_edit *edits,size_t n) {
    for(size_t i=0;i<n;i++) {
        if(edits[i].offset+4>m->file_image_len || diva_word(m->base+edits[i].offset)!=edits[i].before) {
            LOG("[DivaMix+] %s skipped: unexpected instruction at %x",label,edits[i].offset);
            return;
        }
    }
    for(size_t i=0;i<n;i++)memcpy(m->base+edits[i].offset,&edits[i].after,4);
    LOG("[DivaMix+] %s applied",label);
}
#define DCHANGE(label,...) do {const diva_edit edits[]={__VA_ARGS__}; diva_group(m,label,edits,sizeof(edits)/sizeof(*edits));}while(0)
// ThumbnailLoader.cpp loads additional sets on the game's own thread.
// Extend the two stock SPR_SEL_PVTMB calls at boot, retaining ID 4527.
// Both sequences live in verified unused padding of the final RX page.
static void diva_thumbnails(module_t *m,int count){
    if(count<=0 || count>24)return;
    uint32_t start=0x9fad40, cur=start,code[192];
    if(diva_word(m->base+0x77734)!=0x94166a1b || diva_word(m->base+0x77a24)!=0x9416699f ||
       diva_word(m->base+0x611fa0)!=0xa9bd57f6 || diva_word(m->base+0x6120a0)!=0xa9bf7bfd)return;
#define DIV_EMIT(w) do {code[(cur-start)/4]=(w);cur+=4;}while(0)
#define DIV_CALL(pc,to) (0x94000000u | ((((uint32_t)(to)-(pc))>>2)&0x03ffffffu))
    DIV_EMIT(0xa9bf7bf3); // save x19,lr
    DIV_EMIT(0xaa0103f3); // preserve output string_view pointer
    DIV_EMIT(DIV_CALL(cur,0x611fa0));
    for(int i=0;i<count;i++){
        DIV_EMIT(0x52800000u+32u*(6000+i));
        DIV_EMIT(0xaa1303e1);
        DIV_EMIT(0xa9007e7f); // reset the scratch string_view
        DIV_EMIT(DIV_CALL(cur,0x611fa0));
    }
    DIV_EMIT(0xa8c17bf3); DIV_EMIT(0xd65f03c0);
    uint32_t poll=cur;
    DIV_EMIT(0xa9bf7bf3);
    DIV_EMIT(DIV_CALL(cur,0x6120a0));
    for(int i=0;i<count;i++){
        DIV_EMIT(0x37000000u+32u*3*(count-i)); // tbnz w0,0,done
        DIV_EMIT(0x52800000u+32u*(6000+i));
        DIV_EMIT(DIV_CALL(cur,0x6120a0));
    }
    DIV_EMIT(0xa8c17bf3); DIV_EMIT(0xd65f03c0);
    if(cur>0x9fb000)return;
    for(uint32_t p=start;p<cur;p+=4)if(diva_word(m->base+p))return;
    memcpy(m->base+start,code,cur-start);
    DCHANGE("custom thumbnail sets",{0x77734,0x94166a1b,DIV_CALL(0x77734,start)},
            {0x77a24,0x9416699f,DIV_CALL(0x77a24,poll)});
#undef DIV_EMIT
#undef DIV_CALL
}
// SetCameraData in the supplied US 1.0.6 freecam.cpp restores a scripted
// shot before each draw. Match its camera-only override while a manual
// shot is live. This uses the same reserved game text page as thumbnails.
// The read-only adapter is created at boot, never edited during playback.
static _Atomic uint32_t diva_manual_shot;
static int diva_camera_supported;
static void diva_prepare_camera(module_t *m){
    const uint32_t set=0x25f250, slot=0x9fafe0;
    if(diva_word(m->base+set)!=0xf8404008 || diva_word(m->base+set+4)!=0xb9400c09 ||
       diva_word(m->base+set+8)!=0x905950ea)return;
    for(uint32_t p=slot;p<slot+32;p+=4)if(diva_word(m->base+p))return;
    const uint32_t camera[]={
        0x580000c8, // ldr x8, manual shot flag address
        0x88dffd08, // ldar w8,[x8]
        0x35000068, // cbnz w8, return
        0xf8404008, // original camera load
        0x14000000u | (((set+4-(slot+16))>>2)&0x03ffffffu),
        0xd65f03c0
    };
    uintptr_t flag=(uintptr_t)&diva_manual_shot;
    memcpy(m->base+slot,camera,sizeof camera);
    memcpy(m->base+slot+sizeof camera,&flag,sizeof flag);
    DCHANGE("PV camera control",{set,0xf8404008,0x14000000u|((slot-set)>>2)});
    diva_camera_supported=1;
}
static void diva_plugin_boot(module_t *m) {
    if(strcmp(m->name,"main"))return;
    if(strcmp(m->build_id,"179265bd41f7781dac979e7770201124") || m->file_image_len!=0xce8000 ||
       m->image_size!=0xbea10000 || m->data_off!=0xc9d000 || m->text_end!=0x9fad40 ||
       diva_word(m->base+0x49bbc4)!=0xf9457508 || diva_word(m->base+0x4a0154)!=0xbd19d400) {
        LOG("[DivaMix+] unsupported main, game adjustments disabled");return;
    }
    diva_main=m->base;
    // Song selection can request a looping star animation before its chart
    // has a rating. Only half-star indices 2..20 have level_star layers.
    // Share the existing setup at 12ab68 with Random and take the game's
    // level_star_none path at 12ab9c for absent charts, ratings or names.
    DCHANGE("song list rating fallback",
        {0x12ab2c,0x34000156,0x350000f6}, // Random -> 12ab48
        {0x12ab30,0xb0005bc8,0x34000377}, // no chart -> none
        {0x12ab34,0x91348108,0xb9404fe9}, // w9 = rating
        {0x12ab38,0x8b1a0275,0x5100092a}, // w10 = rating - 2
        {0x12ab3c,0xf8787904,0x7100495f}, // unsigned compare with 18
        {0x12ab40,0xb9700ea2,0x540002e8}, // outside table -> none
        {0x12ab44,0xaa1c03e0,0x14000005}, // lookup -> 12ab58
        {0x12ab50,0x1400000c,0x14000006}, // Random -> common setup
        {0x12ab58,0xb9404fe9,0xb0005bc8},
        {0x12ab5c,0xb0005bc8,0x9131e108},
        {0x12ab60,0x9131e108,0xf8695901},
        {0x12ab64,0xf8695901,0xb40001c1}, // empty layer -> none
        {0x12ab68,0xb0005bc8,0xb0005bc8},
        {0x12ab9c,0xb0005bc8,0xb0005bc8},
        {0x12abb4,0xd0004d61,0xd0004d61},
        {0x12abb8,0x91077421,0x91077421});
    const char *thumbs=getenv("DIVAMIX_THUMBS");
    if(thumbs){
        LOG("[DivaMix+] custom song library active, %s thumbnail sets",thumbs);
        diva_thumbnails(m,atoi(thumbs));
    }
    diva_prepare_camera(m);
    uint32_t ret=0xd65f03c0u,nop=0xd503201fu,zero=0x52800000u,one=zero+32;
    // MikuMikuSwitchPlugin FTRestoration::init / extraFtGraphics.
    // Validate the entire lighting and blur group before changing any flags.
    if(DOPT(D_FT_LIGHT)==1 && DOPT(D_FT_FULL)==1)DCHANGE("Future Tone graphics",
        {0x20b7e0,0x900056a8,zero},{0x20b7e4,0xf9444908,ret},
        {0x20b940,0x900056a8,one},{0x20b944,0xf9444908,ret},
        {0x20c140,0xf0005688,zero},{0x20c144,0xf9444908,ret},
        {0x20c9f0,0xf0005689,one},{0x20c9f4,0xf9444929,ret},
        {0x20cab0,0xf0005688,zero},{0x20cab4,0xf9444908,ret},
        {0x20b098,0x320003e1,0x52800001},
        {0x20b800,0x900056a8,ret},{0x20b8c0,0x900056a8,ret},
        {0x20b910,0x900056a8,ret},{0x20b960,0x900056a8,ret},
        {0x20b990,0x900056a8,ret},{0x20c160,0xf0005688,ret},
        {0x20c430,0xf0005688,ret},{0x20c460,0xf0005688,ret},
        {0x20c630,0xf0005688,ret},{0x20c660,0xf0005688,ret},
        {0x20c870,0xf0005688,ret},{0x20c8c0,0xf0005688,ret},
        {0x20c910,0xf0005688,ret},{0x20c960,0xf0005688,ret},
        {0x20ca50,0xf0005688,ret},{0x20ca80,0xf0005688,ret},
        {0x20cad0,0xf0005688,ret},{0x20cb30,0xf0005688,ret},
        {0x20cb80,0xf0005688,ret},{0x20cc20,0xf0005688,ret},
        {0x20c7b0,0xf0005688,ret},{0x2146d0,0x5291f288,ret});
    // Both readers of the parsed -ui_ps4 mode. Retain the Switch song
    // database, platform assets and other command-line flags.
    if(DOPT(D_FT_UI)==1)DCHANGE("Future Tone UI preview",
        {0x201e08,0x39420d00,one},{0x201e40,0x39420d08,0x52800028});
    // FTRestoration.cpp shadow targets 1, 3 and 4. Keep the two filtered
    // 256px maps and the independent post-processing targets unchanged.
    int map=DOPT(D_SHADOW_MAP);
    const int ft_lite = DOPT(D_FT_LIGHT)==1 && DOPT(D_FT_FULL)!=1;
    // Keep skin shading active on the non-toon path. Reduce offscreen maps
    // instead of dropping the face pass. Explicit map sizes win.
    if(map<0 && ft_lite)map=512;
    if(map==512 || map==768){
        uint32_t w=0x52800001u+32u*map,h=w+1;
        DCHANGE("reduced shadow maps",
            {0x5e5dcc,0x321603e1,w},{0x5e5dd0,0x321603e2,h},
            {0x5e5e34,0x321603e1,w},{0x5e5e38,0x321603e2,h},
            {0x5e5e58,0x321603e1,w},{0x5e5e5c,0x321603e2,h});
    }
    int aa=DOPT(D_AA),filter=DOPT(D_FILTER);
    if(aa>=0 && aa<=2) DCHANGE("anti-aliasing",
        {0x20c590,0xf0005688,aa==1?one:zero},{0x20c594,0xf9444908,ret},
        {0x20c5e0,0xf0005688,aa==2?one:zero},{0x20c5e4,0xf9444908,ret});
    if(filter>=0 && filter<=5) {
        uint32_t mov=0x52800008u+32u*filter;
        DCHANGE("magnification filter",{0x4ac774,0xb959e288,mov},{0x4ac794,0xb959e288,mov},
                {0x4a1134,0x320007e8,mov},{0x4a1138,0x1a9f1508,nop});
    }
    if(DOPT(D_SSS)==1 || ft_lite)DCHANGE("subsurface scattering",{0x20b850,0x900056a8,one},{0x20b854,0xf9444908,ret});
    if(DOPT(D_TAA)==1)DCHANGE("temporal AA",
        {0x481b40,0x94007a40,nop},{0x20c3d0,0xf0005689,one},{0x20c3d4,0xf9444929,ret},
        {0x4a044c,0xb9000c01,0xb9000c08},{0x4abac0,0x2a1f03fa,0x5280003a},
        {0x4ac018,0x54001b40,nop},{0x4abff8,0xb9402ff7,0x52800037},{0x4abffc,0x34000097,nop},
        {0x4ac0bc,0x7100051f,0x52800049},{0x4ac0c0,0x1a88b2e8,0x4b080128},{0x4ac3fc,0x340000b7,nop},
        {0x4ac87c,0x710006bf,0x710007ff},{0x4ac8a4,0x710006bf,0x710007ff},
        {0x4ac8cc,0x710006bf,0x710007ff},{0x4ac904,0x710006bf,0x710007ff});
    if(DOPT(D_NOREF)==1)DCHANGE("reflections off",{0x62918c,0x1a9f07e8,0x2a1f03e8},{0x629194,0x97fb2c6f,nop});
    if(DOPT(D_NOSHADOW)==1)DCHANGE("shadows off",{0x4f4284,0x320003e9,0x52800009});
    if(DOPT(D_NOSELF)==1)DCHANGE("self shadows off",{0x450cf4,0x39026128,0x3902613f});
    if(DOPT(D_NODOF)==1)DCHANGE("depth of field off",{0x49ba30,0x12000028,ret},{0x49ba90,0xd2a82408,ret});
    for(int i=0;i<2;i++){
        uint32_t w=DOPT(i?D_REFRRES:D_REFRES),off=i?0xb28ca8:0xb28cbc;
        if(w==UINT32_MAX && ft_lite)w=256;
        if(w==256 || w==512 || w==1024)DCHANGE(i?"refraction size":"reflection size",{off,512,w},{off+4,256,w/2});
    }
    if(DOPT(D_LOGOS)==1)DCHANGE("skip logos",{0x77ac0,0xfc1a0fec,one},{0x77ac4,0x6d00abeb,ret});
    // ExPatch from patches.hpp. Only change the in-memory chart availability
    // getter for this exact revision, leaving the player's unlock flags intact.
    if(DOPT(D_DIFFICULTY)==1)DCHANGE("all chart difficulties",{0xca300,0x39447400,one},{0xca304,ret,ret});
    if(DOPT(D_LYRICS)==1 && !memcmp(m->base+0xad358c,".lyric.",7) && !memcmp(m->base+0xae87df,".lyric_",7))
        m->base[0xad358c]=m->base[0xae87df]=0;
    if(DOPT(D_JP)==1)DCHANGE("Japanese",{0x21c964,0xb94a4900,zero},{0x21c974,0xb94a4908,zero+8});
    if(DOPT(D_NOMV)==1)DCHANGE("no PV movies",{0x4ca9a0,0x9123c3e0,0x1400006a},{0x4cab54,0x54001021,0x14000081});
    if(DOPT(D_HANDS)==1)DCHANGE("hand scaling off",{0x185ec0,0xb4004a40,0x14000252});
    if(DOPT(D_CHALLENGE)==1)DCHANGE("challenge time",{0x18c124,0x1a9f07fa,0x320003fa},
        {0x18c144,0x71000d1f,0x7100011f},{0x18bbb8,0x71000d1f,0x7100011f});
    LOG("[DivaMix+] US 1.0.6 graphics adapter ready");
}
#undef DCHANGE
static uintptr_t diva_addr(uint8_t *p) { uintptr_t v; memcpy(&v,p,sizeof(v));return v; }
static uint8_t *diva_data(uintptr_t p,size_t bytes) {
    uintptr_t base=(uintptr_t)diva_main;
    if((p&3) || p<base+0xc9d000 || p>base+0xbea0c000-bytes)return NULL;
    return (uint8_t*)p;
}
// One owner for game data, the guest presentation thread. Restore the last
// game-supplied value on reset, including changes made between songs.
typedef struct { uint8_t *address; uint32_t original,applied; } diva_setting;
static diva_setting diva_live[24];
static int diva_set(int slot,uint8_t *p,int enabled,uint32_t value) {
    diva_setting *s=&diva_live[slot];
    uint32_t old=diva_word(p);
    if(!enabled) {
        if(s->address!=p)return 0;
        s->address=NULL;
        if(old!=s->applied)return 0;
        value=s->original;
    } else {
        if(s->address!=p || old!=s->applied)s->original=old;
        s->address=p; s->applied=value;
    }
    if(old==value)return 0;
    memcpy(p,&value,4);return 1;
}
static uint32_t diva_float(float f) { uint32_t n;memcpy(&n,&f,4);return n; }
// Read the US 1.0.6 scene on the game thread only (PluginHelpUi.cpp).
// The touch and Vulkan threads only consume the published flag.
static _Atomic int diva_menu_faces=1;
static _Atomic int diva_in_round,diva_manual_faces;
int diva_touch_faces(void) {return atomic_load(&diva_menu_faces) || atomic_load(&diva_manual_faces);}
int diva_round(void) {return atomic_load(&diva_in_round);}
void diva_toggle_faces(void) {atomic_fetch_xor(&diva_manual_faces,1);}
#include "diva_camera.inc"
void diva_plugin_frame(void) {
    uint8_t *b=diva_main;
    if(!b)return;
    if(!diva_valid) {
        if(diva_addr(b+0xcdf890)!=(uintptr_t)(b+0x4d488000) ||
           diva_addr(b+0xce1ae8)!=(uintptr_t)(b+0xb2e8b8e8))return;
        // FT's scrolling rows and its fixed header use the same half-star
        // names. A null name selects the entire AET composition on this port.
        // Fill only empty slots, after the game's labels have been loaded.
        if(DOPT(D_FT_UI)==1){
            uint8_t *stars=b+0xca3c78;
            uintptr_t blank=(uintptr_t)(b+0xad81dd),first=diva_addr(stars+16),last=diva_addr(stars+160);
            if(first>=(uintptr_t)b && first<(uintptr_t)(b+0xc9d000-16) &&
               last>=(uintptr_t)b && last<(uintptr_t)(b+0xc9d000-16) &&
               !strcmp((char *)first,"level_star_01") && !strcmp((char *)last,"level_star_10") &&
               !strcmp((char *)blank,"level_star_none")){
                int count=0;
                for(int i=0;i<2;i++)if(!diva_addr(stars+8*i)){
                    memcpy(stars+8*i,&blank,sizeof blank);count++;
                }
                LOG("[DivaMix+] FT unavailable chart labels filled: %d",count);
            }else LOG("[DivaMix+] FT star table did not match");
        }
        diva_valid=1;
        LOG("[DivaMix+] verified render and resolution tables");
    }
    static uint32_t previous=~0u, previous_sub=~0u;
    uint32_t scene=diva_word(b+0xb2b92640), sub=diva_word(b+0xb2b9265c);
    int round_active=(scene==2 || scene==10) && sub==7;
    // The game's own pause menu shares the gameplay scene (freecam.cpp).
    static int was_paused;
    int paused=round_active && diva_word(b+0xbe9b1048)==3;
    int watch=round_active && diva_word(b+0x4d285858)==1 &&
        diva_word(b+0x4d2c9990)==3 && diva_word(b+0xb2e1bbcc)!=1;
    float *view=(float*)diva_data((uintptr_t)(b+0xb2c7b818),8*sizeof(float));
    diva_pv_frame(view,watch && view,paused);
    uint32_t manual=diva_camera_supported && watch && view && (atomic_load(&diva_pv)&DIVA_CAM)!=0;
    if(atomic_exchange(&diva_manual_shot,manual)!=manual)
        LOG("[DivaMix+] PV shot %s",manual?"manual":"scripted");
    if(scene!=previous || sub!=previous_sub || paused!=was_paused){
        was_paused=paused;
        atomic_store(&diva_manual_faces,0);
        atomic_store(&diva_in_round,round_active && !paused);
        previous=scene; previous_sub=sub;
        // Selection is 2/5 and a live round is 2/7 on US 1.0.6.
        int faces=!round_active || paused;
        atomic_store(&diva_menu_faces,faces);
        LOG("[DivaMix+] scene %u/%u, touch menu buttons %s",scene,sub,faces?"on":"off");
    }
    uint8_t *table=b+0x4d488000ULL+0x65708f90ULL;
    // US plugin RandomInitHook. The menu and shader preferences are independent.
    // Only the explicit FT shading option requests the non-toon profile.
    static int reported=-1; static uint32_t reported_scene=~0u;
    uint8_t *config=diva_data(diva_addr(b+0xcdf838),0x80);
    int ft=DOPT(D_FT_LIGHT)==1;
    if(config && config[0x7f]<=1 && diva_word(table)<=1){
        if(ft){
            config[0x7f]=1;
            diva_set(16,table,1,0);
            // Keep the FT material flags independent of output height and shadow-map size.
            // Heavy blur and postprocessing remain exclusive to Extra FT effects.
            diva_set(17,table+4,1,0x00b0811a);
        }
        // FTRestoration: native -aa. Keep SSAA independent of the FT look.
        if(DOPT(D_SSAA)==1 && diva_word(config+0x28)<=1)
            diva_set(18,config+0x28,1,1);
        if(reported!=ft || scene!=reported_scene){
            LOG("[DivaMix+] extra FT %d, SSAA requested %d, native aa %u", DOPT(D_FT_FULL)==1,DOPT(D_SSAA)==1,diva_word(config+0x28));
            LOG("[DivaMix+] character shading %s, no_npr %d, ADP %u, graphics flags %08x",
                ft?"Future Tone":"game default",config[0x7f],diva_word(table),diva_word(table+4));
            reported=ft; reported_scene=scene;
        }
    }
    int scale=DOPT(D_SCALE),fixed=scale>=300 && scale<1000;
    for(int i=0;i<5;i++)diva_set(1+i,table+0xec+4*i,fixed,diva_float(scale*.001f));
    int sh=DOPT(D_SHADOW),re=DOPT(D_REFLECT);
    diva_set(6,table+0x100,sh>=0 && sh<=100,diva_float(sh*.01f));
    diva_set(7,table+0x108,re>=0 && re<=100,diva_float(re*.01f));
    if(DOPT(D_NOSHADOW)==1){b[0xb2e95308]=0;b[0xb2e94498]=0;}
    if(DOPT(D_NODOF)==1){b[0xb2e8b968]=1;b[0xb2e8b8f4]=0;}
    uint8_t *render=diva_data(diva_addr(b+0xb2e8b8e8),0x1a48);
    static int last=-2,ready;
    if(last!=scale || ready!=(render!=NULL)){
        last=scale;ready=render!=NULL;
        LOG("[DivaMix+] stage scale %d/1000 (-1 = game), post-process context %s",last,ready?"ready":"pending");
    }
    if(!render)return;
    int tone=DOPT(D_TONE);
    int dirty=diva_set(8,render+0x19c4,tone>=0 && tone<=3,(uint32_t)tone);
    // Verified against 1.0.6 setters. Gamma is at 19d4, not the UI readback field.
    static const unsigned offsets[]={0x19c8,0x19d4,0x17f4,0x1a14,0x1a18,0x1a1c};
    static const int keys[]={D_EXP,D_GAMMA,D_SAT,D_SUB,D_EDGE,D_MIN};
    static const int limits[]={500,300,100,100,100,100};
    for(int i=0;i<6;i++) {
        int v=DOPT(keys[i]);
        dirty|=diva_set(9+i,render+offsets[i],v>=0 && v<=limits[i],diva_float(v*.01f));
    }
    uint8_t *ctx=diva_data(diva_addr(render+0x1a40),0xb74);
    int pse=DOPT(D_PSE);
    if(ctx)dirty|=diva_set(15,ctx+0xb70,pse>=0 && pse<=100,diva_float(pse*.01f));
    if(dirty) {
        uint32_t refresh=1;memcpy(render+0x1288,&refresh,4);memcpy(render+0x1a3c,&refresh,4);
    }
}

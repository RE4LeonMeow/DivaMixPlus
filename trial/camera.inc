// PV-only controls adapted from lsmsmx/MikuMikuSwitchPlugin, freecam.cpp.
// Input publishes intent. Only the game presentation thread edits the camera.
#include <math.h>
#include <time.h>
enum { DIVA_PV=1, DIVA_CAM=2, DIVA_CLEAN=4, DIVA_PAUSED=8 };
static _Atomic int diva_pv;
static _Atomic int diva_sticks[2][5];
int diva_pv_status(int clean){
    int state=atomic_load(&diva_pv);
    if(!clean && !diva_camera_supported)return -1;
    return (state&DIVA_PV)?!!(state&(clean?DIVA_CLEAN:DIVA_CAM)):-1;
}
int diva_pv_clean(void){
    return (atomic_load(&diva_pv)&(DIVA_CLEAN|DIVA_PAUSED))==DIVA_CLEAN;
}
void diva_pv_reset_input(void){
    for(int p=0;p<2;p++)for(int i=0;i<5;i++)atomic_store(&diva_sticks[p][i],0);
}
void diva_pv_toggle(int clean){
    if(!clean && !diva_camera_supported)return;
    int old=atomic_load(&diva_pv);
    diva_pv_reset_input();
    while(old&DIVA_PV){
        int next=old^(clean?DIVA_CLEAN:DIVA_CAM);
        if(next&(clean?DIVA_CLEAN:DIVA_CAM))next&=~(clean?DIVA_CAM:DIVA_CLEAN);
        if(atomic_compare_exchange_weak(&diva_pv,&old,next))return;
    }
}
void diva_pv_input(int p,uint64_t *bits,int32_t *x,int32_t *y,int32_t *u,int32_t *v){
    if((atomic_load(&diva_pv)&(DIVA_CAM|DIVA_PAUSED))!=DIVA_CAM)return;
    int a[5]={*x,*y,*u,*v,(int)(*bits&65535)};
    for(int i=0;i<5;i++)atomic_store(&diva_sticks[p][i],a[i]);
    *bits&=(1u<<10)|1u; // Plus and A remain available.
    *x=*y=*u=*v=0;
}
static float diva_axis(int index){
    int value=atomic_load(&diva_sticks[0][index])+atomic_load(&diva_sticks[1][index]);
    return abs(value)<3500?0:fmaxf(-1,fminf(1,value/32767.f));
}
static int diva_key(int b,int index){return (b>>index)&1;}
static void diva_pv_frame(float *camera,int available,int paused){
    static int held;
    static float shot[8],last[8],yaw,pitch;
    static double prev;
    if(!available){
        if(atomic_exchange(&diva_pv,0))diva_pv_reset_input();
        held=0;return;
    }
    atomic_fetch_or(&diva_pv,DIVA_PV);
    if(paused){
        if(!(atomic_fetch_or(&diva_pv,DIVA_PAUSED)&DIVA_PAUSED))diva_pv_reset_input();
        return;
    }
    int mode=atomic_fetch_and(&diva_pv,~DIVA_PAUSED);
    if(!(mode&DIVA_CAM)){
        // The next scripted shot takes ownership on resume, without rewinding the PV.
        held=0;return;
    }
    float current[8];memcpy(current,camera,sizeof current);
    for(int i=0;i<8;i++)if(!isfinite(current[i])||fabsf(current[i])>100000)goto cancel;
    if(current[7]<=0 || current[7]>200)goto cancel;
    struct timespec ts;clock_gettime(CLOCK_MONOTONIC,&ts);
    double now=ts.tv_sec+ts.tv_nsec*1.e-9;
    float dt=held?fminf(.05f,fmaxf(0,(float)(now-prev))):0;
    prev=now;
    int b=atomic_load(&diva_sticks[0][4])|atomic_load(&diva_sticks[1][4]);
    if(!held || memcmp(current,shot,sizeof shot))memcpy(last,current,sizeof last);
    if(!held || diva_key(b,3)){
        memcpy(shot,last,sizeof shot);
        float x=shot[3]-shot[0],y=shot[4]-shot[1],z=shot[5]-shot[2];
        if(x*x+y*y+z*z<.000001f)goto cancel;
        yaw=atan2f(x,-z);pitch=atan2f(y,hypotf(x,z));
        held=1;
    }
    float speed=(diva_key(b,9)?8.f:2.f)*dt;
    float forward=diva_axis(1)+diva_key(b,13)-diva_key(b,15);
    float right=diva_axis(0)+diva_key(b,14)-diva_key(b,12);
    yaw=remainderf(yaw+diva_axis(2)*dt*1.7f,6.2831853f);
    pitch=fmaxf(-1.55f,fminf(1.55f,pitch+diva_axis(3)*dt*1.7f));
    shot[0]+=speed*(forward*sinf(yaw)+right*cosf(yaw));
    shot[2]+=speed*(right*sinf(yaw)-forward*cosf(yaw));
    shot[1]+=speed*(diva_key(b,2)-diva_key(b,1));
    shot[3]=shot[0]+sinf(yaw)*cosf(pitch);
    shot[4]=shot[1]+sinf(pitch);
    shot[5]=shot[2]-cosf(yaw)*cosf(pitch);
    int delta=diva_key(b,6)-diva_key(b,7);
    if(diva_key(b,8))shot[6]=remainderf(shot[6]+delta*dt*60,360.f);
    else if(delta)shot[7]=fminf(150,fmaxf(5,shot[7]+delta*dt*35));
    memcpy(camera,shot,sizeof shot);
    return;
cancel:
    atomic_fetch_and(&diva_pv,~DIVA_CAM);
    held=0;diva_pv_reset_input();
}

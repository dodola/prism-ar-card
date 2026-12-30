#include <jni.h>
#include <android/bitmap.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "yuv_fast.h"
#define JFUNC(name) JNIEXPORT JNICALL Java_studio_luma_prism_Engine_##name
extern void *create_detector(void);
extern void *create_track(void);
extern void free_detector(void *);
extern void free_track(void *);
extern int find_pair(void *,unsigned char *,int,int,int,float *);
extern int find_pair_local(void *,const unsigned char *,int,int,int,const float *,float *);
extern int track_pair(void *,const float *,int,int,int,double,double,float *);
extern void *art_create(void);
extern void art_destroy(void*);
extern int art_add(void*,const unsigned char*,int,int,int,int);
extern int art_track(void*,const unsigned char*,int,int,int,double,double,float*);
extern int art_card(void*,float*);
extern int art_quality(const unsigned char*,int,int,int);
extern int art_corners(const unsigned char*,int,int,int,float*);
extern void *finger_create(const unsigned char*,int,const unsigned char*,int);
extern void finger_destroy(void*);
extern int finger_find(void*,const unsigned char*,int,int,int,int,float*);
typedef struct {
    void *det,*tr,*art;
    int faceCount,artHeld,tagHeld,turn,tagWidth,tagHeight,tagMiss;
    float tagBox[16];
} State;
jlong JFUNC(open)(JNIEnv *env,jclass c){
    State *s=calloc(1,sizeof(State));
    if(!s)return 0;
    s->det=create_detector();s->tr=create_track();s->art=art_create();
    return (jlong)(intptr_t)s;
}
void JFUNC(close)(JNIEnv *env,jclass c,jlong p){
    State *s=(State*)(intptr_t)p;
    if(!s)return;
    free_detector(s->det);free_track(s->tr);art_destroy(s->art);free(s);
}
static int getImage(JNIEnv *e,jobject bmp,AndroidBitmapInfo *n,uint8_t **data){
    return bmp && AndroidBitmap_getInfo(e,bmp,n)==0 && n->format==ANDROID_BITMAP_FORMAT_RGBA_8888 &&
           AndroidBitmap_lockPixels(e,bmp,(void**)data)==0;
}
jint JFUNC(add)(JNIEnv *e,jclass c,jlong p,jobject b,jint id){
    State *s=(State*)(intptr_t)p;
    AndroidBitmapInfo n; uint8_t *pixels;
    if(!s||!s->art||id<1||!getImage(e,b,&n,&pixels))return 0;
    int ok=art_add(s->art,pixels,n.width,n.height,n.stride,id);
    AndroidBitmap_unlockPixels(e,b);
    if(ok>0)s->faceCount++;
    return ok;
}
jint JFUNC(quality)(JNIEnv *e,jclass c,jobject b){
    AndroidBitmapInfo n; uint8_t *pixels;
    if(!getImage(e,b,&n,&pixels))return 0;
    int score=art_quality(pixels,n.width,n.height,n.stride);
    AndroidBitmap_unlockPixels(e,b);
    return score;
}
jboolean JFUNC(corners)(JNIEnv *e,jclass c,jobject b,jfloatArray a){
    AndroidBitmapInfo n;uint8_t *pixels;float xy[8]={0};
    if(!a||(*e)->GetArrayLength(e,a)<8||!getImage(e,b,&n,&pixels))return JNI_FALSE;
    int ok=art_corners(pixels,n.width,n.height,n.stride,xy);
    AndroidBitmap_unlockPixels(e,b);
    if(ok)(*e)->SetFloatArrayRegion(e,a,0,8,xy);
    return ok?JNI_TRUE:JNI_FALSE;
}
jlong JFUNC(openHand)(JNIEnv *e,jclass c,jbyteArray first,jbyteArray second){
    if(!first||!second)return 0;
    int p=(*e)->GetArrayLength(e,first),h=(*e)->GetArrayLength(e,second);
    jbyte *a=(*e)->GetByteArrayElements(e,first,NULL);
    if(!a)return 0;
    jbyte *b=(*e)->GetByteArrayElements(e,second,NULL);
    void *engine=b?finger_create((unsigned char*)a,p,(unsigned char*)b,h):NULL;
    (*e)->ReleaseByteArrayElements(e,first,a,JNI_ABORT);
    if(b)(*e)->ReleaseByteArrayElements(e,second,b,JNI_ABORT);
    return (jlong)(intptr_t)engine;
}
void JFUNC(closeHand)(JNIEnv *e,jclass c,jlong p){if(p)finger_destroy((void*)(intptr_t)p);}
jboolean JFUNC(point)(JNIEnv *e,jclass c,jlong p,jobject b,jint rotation,jfloatArray a){
    AndroidBitmapInfo n;uint8_t *pixels;float xyz[3]={0};
    if(!p||!a||(*e)->GetArrayLength(e,a)<3||!getImage(e,b,&n,&pixels))return JNI_FALSE;
    int ok=finger_find((void*)(intptr_t)p,pixels,n.width,n.height,n.stride,rotation,xyz);
    AndroidBitmap_unlockPixels(e,b);
    if(ok)(*e)->SetFloatArrayRegion(e,a,0,3,xyz);
    return ok?JNI_TRUE:JNI_FALSE;
}
static inline uint8_t sat(int x){return x<0?0:x>255?255:x;}
static inline void pixel(uint8_t *dst,int l,int r,int g,int b){
    const int y=(l-16)*298+128;
    dst[0]=sat((y+r)>>8);dst[1]=sat((y+g)>>8);dst[2]=sat((y+b)>>8);dst[3]=255;
}
// Only bypass discovery on a nearly uniform image. Keep the normal loss
// handling while a card or the original marker pair is fading out.
static int hasContrast(const uint8_t *y,int w,int h,int stride){
    int lo=255,hi=0;
    for(int j=3;j<h;j+=7){
        const uint8_t *line=y+(size_t)j*stride;
        for(int i=3;i<w;i+=7){
            const int v=line[i];
            if(v<lo)lo=v;
            if(v>hi)hi=v;
            if(hi-lo>=14)return 1;
        }
    }
    return 0;
}
static int analyze(JNIEnv *env,jlong p,uint8_t *y,int w,int h,int stride,jdouble f,jdouble t,jfloatArray arr){
    State *s=(State*)(intptr_t)p;
    float a[16]={0},b[9]={0};
    int textured=hasContrast(y,w,h,stride);
    if(s->faceCount>0 && !s->tagHeld && (textured || s->artHeld)){
        int state=art_track(s->art,y,w,h,stride,f,t,b);
        s->artHeld=state>0;
        if(state>0){
            (*env)->SetFloatArrayRegion(env,arr,0,9,b);
            if(!art_card(s->art,a))memset(a,0,8*sizeof(float));
            (*env)->SetFloatArrayRegion(env,arr,9,8,a);
            return state;
        }
    }
    int mask=0;
    if(textured && (!s->faceCount || s->tagHeld || s->turn++%2==0)){
        if(s->tagHeld && s->tagWidth==w && s->tagHeight==h && !s->tagMiss)
            mask=find_pair_local(s->det,y,w,h,stride,s->tagBox,a);
        else
            mask=find_pair(s->det,y,w,h,stride,a);
    }
    int lock=track_pair(s->tr,a,mask,w,h,f,t,b);
    // A failed local decode is never reused as a fresh pose. Let the existing
    // short occlusion bridge expire normally, and search globally next frame.
    s->tagMiss=lock!=2;
    if(lock==2){
        memcpy(s->tagBox,a,sizeof(s->tagBox));
        s->tagWidth=w;s->tagHeight=h;
    }
    s->tagHeld=lock>0;
    (*env)->SetFloatArrayRegion(env,arr,0,9,b);
    (*env)->SetFloatArrayRegion(env,arr,9,16,a);
    return 4*lock+mask;
}
// Detach the luma plane before the camera buffer is returned to the HAL.
jboolean JFUNC(copyGray)(JNIEnv *e,jclass c,jobject src,jobject dst,jint w,jint h,jint stride){
    uint8_t *a=(*e)->GetDirectBufferAddress(e,src),*b=(*e)->GetDirectBufferAddress(e,dst);
    if(!a||!b||w<1||h<1||stride<w||
       (*e)->GetDirectBufferCapacity(e,src)<(jlong)(h-1)*stride+w||
       (*e)->GetDirectBufferCapacity(e,dst)<(jlong)w*h)return JNI_FALSE;
    if(stride==w)memcpy(b,a,(size_t)w*h);
    else for(int j=0;j<h;j++)memcpy(b+j*w,a+j*stride,w);
    return JNI_TRUE;
}
jint JFUNC(track)(JNIEnv *e,jclass c,jlong p,jobject gray,jint w,jint h,jdouble f,jdouble t,jfloatArray arr){
    uint8_t *y=(*e)->GetDirectBufferAddress(e,gray);
    if(!p||!y||w<1||h<1||(*e)->GetDirectBufferCapacity(e,gray)<(jlong)w*h||
       !arr||(*e)->GetArrayLength(e,arr)<25)return -1;
    return analyze(e,p,y,w,h,w,f,t,arr);
}
jint JFUNC(convert)(JNIEnv *e,jclass c,jobject bitmap,jobject Y,jobject U,jobject V,
    jint sy,jint su,jint sv,jint pu,jint pv){
    AndroidBitmapInfo info;
    if(AndroidBitmap_getInfo(e,bitmap,&info)!=0||info.format!=ANDROID_BITMAP_FORMAT_RGBA_8888)return -1;
    int w=info.width,h=info.height;
    uint8_t *y=(*e)->GetDirectBufferAddress(e,Y),*u=(*e)->GetDirectBufferAddress(e,U),*v=(*e)->GetDirectBufferAddress(e,V);
    if(!y||!u||!v||sy<w || (w&1)||(h&1)||
       (*e)->GetDirectBufferCapacity(e,Y)<(h-1)*sy+w ||
       (*e)->GetDirectBufferCapacity(e,U)<(h/2-1)*su+(w/2-1)*pu+1 ||
       (*e)->GetDirectBufferCapacity(e,V)<(h/2-1)*sv+(w/2-1)*pv+1)return -1;
    uint8_t *pix;
    if(AndroidBitmap_lockPixels(e,bitmap,(void**)&pix)!=0)return -1;
    if(!prism_fast_yuv(pix,info.stride,w,h,y,u,v,sy,su,sv,pu,pv))for(int j=0;j<h;j+=2){
        const uint8_t *l=y+j*sy,*a=u+(j>>1)*su,*b=v+(j>>1)*sv;
        uint8_t *dst=pix+j*info.stride;
        for(int i=0;i<w;i+=2){
            const int cb=a[(i>>1)*pu]-128,cr=b[(i>>1)*pv]-128;
            const int red=409*cr,green=-100*cb-208*cr,blue=516*cb;
            pixel(dst,l[i],red,green,blue);pixel(dst+4,l[i+1],red,green,blue);
            pixel(dst+info.stride,l[sy+i],red,green,blue);
            pixel(dst+info.stride+4,l[sy+i+1],red,green,blue);dst+=8;
        }
    }
    AndroidBitmap_unlockPixels(e,bitmap);
    return 0;
}
// The in-app sample goes through exactly the same detector as the Y plane.
jint JFUNC(sample)(JNIEnv *e,jclass c,jlong p,jobject bitmap,jdouble f,jfloatArray arr){
    AndroidBitmapInfo n;uint8_t *pix;
    if(!p || AndroidBitmap_getInfo(e,bitmap,&n)!=0 || n.format!=ANDROID_BITMAP_FORMAT_RGBA_8888 ||
       AndroidBitmap_lockPixels(e,bitmap,(void**)&pix)!=0)return -1;
    int w=n.width,h=n.height;
    uint8_t *gray=malloc(w*h);
    if(!gray){AndroidBitmap_unlockPixels(e,bitmap);return -1;}
    for(int j=0;j<h;j++){
        uint8_t *row=pix+n.stride*j;
        for(int i=0;i<w;i++,row+=4)gray[j*w+i]=(row[0]*77+row[1]*150+row[2]*29)>>8;
    }
    AndroidBitmap_unlockPixels(e,bitmap);
    int r=analyze(e,p,gray,w,h,w,f,1.,arr);
    free(gray);return r;
}

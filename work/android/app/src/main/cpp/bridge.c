#include <jni.h>
#include <android/bitmap.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#define JFUNC(name) JNIEXPORT JNICALL Java_studio_luma_prism_Engine_##name
extern void *create_detector(void);
extern void *create_track(void);
extern void free_detector(void *);
extern void free_track(void *);
extern int find_pair(void *,unsigned char *,int,int,int,float *);
extern int track_pair(void *,const float *,int,int,int,double,double,float *);
typedef struct {void *det,*tr;} State;
jlong JFUNC(open)(JNIEnv *env,jclass c){
    State *s=calloc(1,sizeof(State));
    s->det=create_detector();s->tr=create_track();return (jlong)(intptr_t)s;
}
void JFUNC(close)(JNIEnv *env,jclass c,jlong p){
    State *s=(State*)(intptr_t)p;
    if(!s)return;
    free_detector(s->det);free_track(s->tr);free(s);
}
static inline uint8_t sat(int x){return x<0?0:x>255?255:x;}
static inline void pixel(uint8_t *dst,int l,int r,int g,int b){
    const int y=(l-16)*298+128;
    dst[0]=sat((y+r)>>8);dst[1]=sat((y+g)>>8);dst[2]=sat((y+b)>>8);dst[3]=255;
}
static int analyze(JNIEnv *env,jlong p,uint8_t *y,int w,int h,int stride,jdouble f,jdouble t,jfloatArray arr){
    State *s=(State*)(intptr_t)p;
    float a[16],b[9];
    int mask=find_pair(s->det,y,w,h,stride,a);
    int lock=track_pair(s->tr,a,mask,w,h,f,t,b);
    (*env)->SetFloatArrayRegion(env,arr,0,9,b);
    (*env)->SetFloatArrayRegion(env,arr,9,16,a);
    return 4*lock+mask;
}
jint JFUNC(frame)(JNIEnv *e,jclass c,jlong p,jobject bitmap,jobject Y,jobject U,jobject V,
    jint sy,jint su,jint sv,jint pu,jint pv,jdouble f,jdouble t,jfloatArray arr){
    AndroidBitmapInfo info;
    if(!p||AndroidBitmap_getInfo(e,bitmap,&info)!=0||info.format!=ANDROID_BITMAP_FORMAT_RGBA_8888)return -1;
    int w=info.width,h=info.height;
    uint8_t *y=(*e)->GetDirectBufferAddress(e,Y),*u=(*e)->GetDirectBufferAddress(e,U),*v=(*e)->GetDirectBufferAddress(e,V);
    if(!y||!u||!v||sy<w || (w&1)||(h&1)||
       (*e)->GetDirectBufferCapacity(e,Y)<(h-1)*sy+w ||
       (*e)->GetDirectBufferCapacity(e,U)<(h/2-1)*su+(w/2-1)*pu+1 ||
       (*e)->GetDirectBufferCapacity(e,V)<(h/2-1)*sv+(w/2-1)*pv+1)return -1;
    uint8_t *pix;
    if(AndroidBitmap_lockPixels(e,bitmap,(void**)&pix)!=0)return -1;
    for(int j=0;j<h;j+=2){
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
    return analyze(e,p,y,w,h,sy,f,t,arr);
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

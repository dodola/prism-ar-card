#include "apriltag.h"
#include "tag36h11.h"
#include <string.h>
#include <math.h>

typedef struct {
    apriltag_detector_t *td;
    apriltag_family_t *family;
    unsigned char *tile;
    size_t tileSize;
} Prism;

void *create_detector(void) {
    Prism *s=calloc(1,sizeof(Prism));
    s->family=tag36h11_create();
    s->td=apriltag_detector_create();
    apriltag_detector_add_family_bits(s->td,s->family,2);
    s->td->nthreads=3;
    s->td->refine_edges=true;
    s->td->decode_sharpening=0.25;
    return s;
}
void free_detector(void *handle) {
    Prism *s=(Prism*)handle;
    if (!s) return;
    apriltag_detector_destroy(s->td);
    tag36h11_destroy(s->family);
    free(s->tile);
    free(s);
}
// Output slots are keyed by ID, never by screen position.
static int decode(Prism *s,unsigned char *y,int width,int height,int stride,float decimate,float *out) {
    image_u8_t im={.width=width, .height=height, .stride=stride, .buf=y};
    s->td->quad_decimate=decimate;
    zarray_t *all=apriltag_detector_detect(s->td,&im);
    float best[2]={0,0};
    int found=0;
    memset(out,0,16*sizeof(float));
    for(int i=0;i<zarray_size(all);i++){
        apriltag_detection_t *d=NULL;
        zarray_get(all,i,&d);
        const int k=d->id-2;
        if(k<0 || k>1 || d->decision_margin<20 || (d->hamming>1 && d->decision_margin<35))continue;
        const float score=d->decision_margin/(1+d->hamming);
        if(score<=best[k])continue;
        best[k]=score;
        found|=1<<k;
        for(int j=0;j<4;j++){
            const int index=(6-j)%4;  // printed orientation -> TL, TR, BR, BL
            out[k*8+j*2]=(float)d->p[index][0];
            out[k*8+j*2+1]=(float)d->p[index][1];
        }
    }
    apriltag_detections_destroy(all);
    return found;
}

int find_pair(void *handle,unsigned char *y,int width,int height,int stride,float *out) {
    Prism *s=(Prism*)handle;
    s->td->nthreads=3;
    return decode(s,y,width,height,stride,width>=1100?1.5f:1.f,out);
}

// After acquisition the two tags usually occupy just a few percent of the
// frame. Keep AprilTag ID verification and full-resolution edge refinement,
// but restrict quad discovery to padded tiles around the last measurements.
int find_pair_local(void *handle,const unsigned char *y,int w,int h,int stride,
                    const float *prior,float *out) {
    Prism *s=(Prism*)handle;
    int mask=0;
    memset(out,0,16*sizeof(float));
    // No worker-pool synchronisation while tracking these small images.
    s->td->nthreads=1;
    for(int k=0;k<2;k++){
        const float *p=prior+8*k;
        float x0=p[0],x1=p[0],y0=p[1],y1=p[1],shortEdge=(float)w;
        for(int j=0;j<8;j+=2){
            int next=(j+2)%8;
            shortEdge=fminf(shortEdge,hypotf(p[next]-p[j],p[next+1]-p[j+1]));
            x0=fminf(x0,p[j]);x1=fmaxf(x1,p[j]);
            y0=fminf(y0,p[j+1]);y1=fmaxf(y1,p[j+1]);
        }
        if(!(shortEdge>=8 && x0>=0 && x1<=w && y0>=0 && y1<=h))continue;
        float pad=fmaxf(25.f,.66f*fmaxf(x1-x0,y1-y0));
        int x=(int)fmaxf(0,x0-pad),top=(int)fmaxf(0,y0-pad);
        int width=(int)fminf((float)w,ceilf(x1+pad))-x;
        int height=(int)fminf((float)h,ceilf(y1+pad))-top;
        size_t bytes=(size_t)width*height;
        if(bytes>s->tileSize){
            size_t capacity=(bytes+4095)&~(size_t)4095;
            unsigned char *tmp=realloc(s->tile,capacity);
            if(!tmp)continue;
            s->tile=tmp;s->tileSize=capacity;
        }
        for(int row=0;row<height;row++)
            memcpy(s->tile+(size_t)row*width,y+(size_t)(top+row)*stride+x,width);
        float local[16];
        float factor=shortEdge>=112?3.f:shortEdge>=64?2.f:shortEdge>=41?1.5f:1.f;
        if(!(decode(s,s->tile,width,height,width,factor,local)&(1<<k)))continue;
        for(int j=8*k;j<8*k+8;j+=2){
            out[j]=local[j]+x;
            out[j+1]=local[j+1]+top;
        }
        mask|=1<<k;
    }
    return mask;
}

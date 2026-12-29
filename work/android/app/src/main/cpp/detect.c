#include "apriltag.h"
#include "tag36h11.h"
#include <string.h>
#include <math.h>

typedef struct {
    apriltag_detector_t *td;
    apriltag_family_t *family;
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
    free(s);
}
// Output slots are keyed by ID, never by screen position.
int find_pair(void *handle,unsigned char *y,int width,int height,int stride,float *out) {
    Prism *s=(Prism*)handle;
    image_u8_t im={.width=width, .height=height, .stride=stride, .buf=y};
    s->td->quad_decimate=width>=1100?1.5f:1.f;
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

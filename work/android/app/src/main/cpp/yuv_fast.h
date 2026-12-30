#ifndef PRISM_YUV_FAST_H
#define PRISM_YUV_FAST_H
#include <stdint.h>
#include <stddef.h>

// Android YUV_420_888 may expose two independently bounded byte buffers for
// the same interleaved chroma row. Never assume aliasing or read the last
// (unused) byte after a plane's final chroma sample.
#if defined(__ARM_NEON) || defined(__ARM_NEON__)
#include <arm_neon.h>
typedef struct { int32x4_t lo, hi; } prism_yuv_delta;
static inline int16x8_t prism_chroma(const uint8_t *row, int x, int step, int w){
    uint8x8_t samples;
    if(step==1) samples=vld1_u8(row+(x>>1));
    else if(x+16<w) samples=vld2_u8(row+x).val[0];
    else samples=vld2_u8(row+x-1).val[1]; // x>0 on the final full block
    return vreinterpretq_s16_u16(vsubl_u8(samples,vdup_n_u8(128)));
}
static inline prism_yuv_delta prism_mul16(int16x8_t x, int16_t k){
    prism_yuv_delta a={vmull_n_s16(vget_low_s16(x),k),vmull_n_s16(vget_high_s16(x),k)};
    return a;
}
static inline uint8x8_t prism_channel8(prism_yuv_delta y, prism_yuv_delta delta){
    uint16x8_t scaled=vcombine_u16(vqrshrun_n_s32(vaddq_s32(y.lo,delta.lo),8),
                                   vqrshrun_n_s32(vaddq_s32(y.hi,delta.hi),8));
    return vqmovn_u16(scaled);
}
static inline uint8x16_t prism_channel16(prism_yuv_delta even,prism_yuv_delta odd,
                                        prism_yuv_delta delta){
    uint8x8x2_t pair=vzip_u8(prism_channel8(even,delta),prism_channel8(odd,delta));
    return vcombine_u8(pair.val[0],pair.val[1]);
}
static inline void prism_row16(uint8_t *out, const uint8_t *y,
                               prism_yuv_delta r, prism_yuv_delta g, prism_yuv_delta b) {
    uint8x8x2_t l=vld2_u8(y);
    prism_yuv_delta even=prism_mul16(vreinterpretq_s16_u16(vsubl_u8(l.val[0],vdup_n_u8(16))),298);
    prism_yuv_delta odd=prism_mul16(vreinterpretq_s16_u16(vsubl_u8(l.val[1],vdup_n_u8(16))),298);
    uint8x16x4_t color={{prism_channel16(even,odd,r),prism_channel16(even,odd,g),
                         prism_channel16(even,odd,b),vdupq_n_u8(255)}};
    vst4q_u8(out,color);
}
#elif defined(__SSE2__) || defined(_M_X64)
#include <emmintrin.h>
#include <string.h>
static inline __m128i prism_chroma(const uint8_t *row, int x, int step, int w){
    __m128i values;
    if(step==1){
        values=_mm_unpacklo_epi8(_mm_loadl_epi64((const __m128i*)(row+(x>>1))),_mm_setzero_si128());
    }else if(x+16<w){
        values=_mm_and_si128(_mm_loadu_si128((const __m128i*)(row+x)),_mm_set1_epi16(255));
    }else{
        values=_mm_srli_epi16(_mm_loadu_si128((const __m128i*)(row+x-1)),8);
    }
    return _mm_sub_epi16(values,_mm_set1_epi16(128));
}
static inline __m128i prism_channel8(__m128i even, __m128i odd, __m128i delta){
    __m128i a=_mm_srai_epi32(_mm_add_epi32(even,delta),8);
    __m128i b=_mm_srai_epi32(_mm_add_epi32(odd,delta),8);
    __m128i lanes=_mm_packs_epi32(a,b);
    __m128i bytes=_mm_packus_epi16(lanes,lanes);
    return _mm_unpacklo_epi8(bytes,_mm_srli_si128(bytes,4));
}
static inline void prism_row8(uint8_t *out,const uint8_t *y,__m128i r,__m128i g,__m128i b){
    __m128i l=_mm_loadl_epi64((const __m128i*)y);
    l=_mm_sub_epi16(_mm_unpacklo_epi8(l,_mm_setzero_si128()),_mm_set1_epi16(16));
    __m128i even=_mm_madd_epi16(l,_mm_set1_epi32(298));
    __m128i odd=_mm_madd_epi16(l,_mm_set1_epi32(298<<16));
    __m128i rg=_mm_unpacklo_epi8(prism_channel8(even,odd,r),prism_channel8(even,odd,g));
    __m128i ba=_mm_unpacklo_epi8(prism_channel8(even,odd,b),_mm_set1_epi8((char)-1));
    _mm_storeu_si128((__m128i*)out,_mm_unpacklo_epi16(rg,ba));
    _mm_storeu_si128((__m128i*)(out+16),_mm_unpackhi_epi16(rg,ba));
}
static inline void prism_rows8(uint8_t *dst, int pitch, const uint8_t *l, int sy, __m128i uv){
    const __m128i bias=_mm_set1_epi32(128);
    __m128i red=_mm_add_epi32(bias,_mm_madd_epi16(uv,_mm_set1_epi32(409<<16)));
    __m128i blue=_mm_add_epi32(bias,_mm_madd_epi16(uv,_mm_set1_epi32(516)));
    __m128i green=_mm_add_epi32(bias,_mm_madd_epi16(uv,_mm_set_epi16(-208,-100,-208,-100,-208,-100,-208,-100)));
    prism_row8(dst,l,red,green,blue);
    prism_row8(dst+pitch,l+sy,red,green,blue);
}
#endif

static inline int prism_fast_yuv(uint8_t* dst,int pitch,int w,int h,
                                 const uint8_t *y,const uint8_t *u,const uint8_t *v,
                                 int sy,int su,int sv,int pu,int pv){
#if defined(__ARM_NEON) || defined(__ARM_NEON__) || defined(__SSE2__) || defined(_M_X64)
    // Frame-level capacity checks belong to the JNI caller. A non-vector
    // layout leaves the destination untouched for the caller's generic path.
    if(!dst||!y||!u||!v||w<32||w>16384||h<2||(w&1)||(h&1)||
       (pu!=1 && pu!=2)||(pv!=1 && pv!=2)||pitch<w*4||sy<w||
       su<(w/2-1)*pu+1||sv<(w/2-1)*pv+1)return 0;
    for(int j=0;j<h;j+=2) {
        const uint8_t *l=y+(size_t)j*sy;
        const uint8_t *a=u+(size_t)(j>>1)*su,*b=v+(size_t)(j>>1)*sv;
        uint8_t *out=dst+(size_t)j*pitch;
        // A partial last block overlaps the previous one by at most 14 pixels.
        // Rewriting those pixels avoids reading into row padding or the next row.
        for(int x=0;;x+=16) {
            if(x>w-16)x=w-16;
#if defined(__ARM_NEON) || defined(__ARM_NEON__)
            int16x8_t cb=prism_chroma(a,x,pu,w),cr=prism_chroma(b,x,pv,w);
            prism_yuv_delta r=prism_mul16(cr,409),g=prism_mul16(cb,-100),blue=prism_mul16(cb,516);
            g.lo=vmlal_n_s16(g.lo,vget_low_s16(cr),-208);
            g.hi=vmlal_n_s16(g.hi,vget_high_s16(cr),-208);
            prism_row16(out+4*x,l+x,r,g,blue);
            prism_row16(out+pitch+4*x,l+sy+x,r,g,blue);
#else
            __m128i cb=prism_chroma(a,x,pu,w),cr=prism_chroma(b,x,pv,w);
            prism_rows8(out+4*x,pitch,l+x,sy,_mm_unpacklo_epi16(cb,cr));
            prism_rows8(out+4*x+32,pitch,l+x+8,sy,_mm_unpackhi_epi16(cb,cr));
#endif
            if(x==w-16)break;
        }
    }
    return 1;
#else
    return 0;
#endif
}
#endif

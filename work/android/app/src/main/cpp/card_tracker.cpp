// Markerless planar card tracking. All camera state belongs to the camera worker.
#include <opencv2/core.hpp>
#include <opencv2/imgproc.hpp>
#include <opencv2/calib3d.hpp>
#include <opencv2/features2d.hpp>
#include <opencv2/video/tracking.hpp>
#include <algorithm>
#include <initializer_list>
#include <utility>
#include <cmath>
#include <cstring>
#include <cstdint>
#if defined(__ARM_NEON)
#include <arm_neon.h>
#elif defined(_MSC_VER) && defined(_M_X64)
#include <intrin.h>
#endif
#include <vector>

namespace {
using cv::Mat;
using P = cv::Point2f;
using Points = std::vector<P>;
using Keys = std::vector<cv::KeyPoint>;
using cv::Vec3d;
using cv::Matx33d;

bool readable(const unsigned char* rgb, int w, int h, int stride) {
    return rgb && w>=32 && h>=32 && w<=16384 && h<=16384 && stride>=4*w;
}
Mat grayFrom(const unsigned char* rgba,int w,int h,int stride) {
    Mat gray;
    cv::cvtColor(Mat(h,w,CV_8UC4,const_cast<unsigned char*>(rgba),stride),gray,cv::COLOR_RGBA2GRAY);
    return gray;
}
Mat atSize(const Mat& src,int longEdge) {
    double ratio=double(longEdge)/std::max(src.cols,src.rows);
    Mat dst;
    cv::resize(src,dst,cv::Size(std::max(1,cvRound(src.cols*ratio)),std::max(1,cvRound(src.rows*ratio))),
               0,0,ratio<1?cv::INTER_AREA:cv::INTER_LINEAR);
    return dst;
}
double area(const Points& p) {
    if(p.size()<3) return 0;
    Points hull;cv::convexHull(p,hull);return cv::contourArea(hull);
}
double move(const Points& a,const Points& b) {
    double d=0;
    for(size_t i=0;i<a.size();++i) d+=cv::norm(a[i]-b[i]);
    return d/a.size();
}
int quality(const Mat& im) {
    Mat a=atSize(im,std::min(440,std::max(im.rows,im.cols)));
    cv::Scalar mean,sigma;cv::meanStdDev(a,mean,sigma);
    if(sigma[0]<8 || std::min(a.rows,a.cols)<54) return 0;
    Keys k;
    cv::ORB::create(850,1.2f,5,12,0,2,cv::ORB::HARRIS_SCORE,31,13)->detect(a,k);
    Points p;
    bool cells[16]={};
    int spread=0;
    for(auto& key:k) {
        auto v=key.pt;
        int i=4*int(4*v.y/a.rows)+int(4*v.x/a.cols);
        if(i>=0 && i<16 && !cells[i]) {cells[i]=true;++spread;}
        p.push_back(v);
    }
    double coverage=area(p)/a.total();
    double support=std::min(1.,k.size()/210.)*std::min(1.,coverage/.35)*std::min(1.,spread/8.);
    if(k.size()<35 || coverage<.081 || spread<4) return 0;
    return cvRound(100*std::sqrt(support)*std::min(1.,sigma[0]/19.));
}

// Reference locations are in card-height units with origin at the artwork centre.
// Each inverted list selects 12 dispersed bits of the 256-bit ORB descriptor.
// Only candidates sharing a bucket incur a full Hamming comparison.
struct SearchIndex {
    static constexpr int tables=12,buckets=4096;
    std::vector<uint16_t> head,links;
    static int key(const unsigned char* bytes,int table) {
        return (bytes[table*2]<<4)|(bytes[table*2+1]&15);
    }
    void build(const Mat& d) {
        head.assign(tables*buckets,0);
        links.resize(d.rows*tables);
        for(int i=0;i<d.rows;++i)for(int j=0;j<tables;++j) {
            auto& h=head[buckets*j+key(d.ptr(i),j)];
            links[i*tables+j]=h;
            h=uint16_t(i+1);
        }
    }
    static int distance(const unsigned char* a,const unsigned char* b) {
#if defined(__ARM_NEON)
        const auto x=veorq_u8(vld1q_u8(a),vld1q_u8(b));
        const auto y=veorq_u8(vld1q_u8(a+16),vld1q_u8(b+16));
        uint8x16_t v=vaddq_u8(vcntq_u8(x),vcntq_u8(y));
        auto sum=vpaddlq_u32(vpaddlq_u16(vpaddlq_u8(v)));
        return int(vgetq_lane_u64(sum,0)+vgetq_lane_u64(sum,1));
#else
        int d=0;
        for(int i=0;i<32;i+=8) {
            uint64_t x,y;
            std::memcpy(&x,a+i,8);std::memcpy(&y,b+i,8);
#if defined(_MSC_VER) && defined(_M_X64)
            d+=int(__popcnt64(x^y));
#elif defined(__GNUC__)
            d+=__builtin_popcountll(x^y);
#else
            uint64_t bits=x^y;
            while(bits){bits&=bits-1;++d;}
#endif
        }
        return d;
#endif
    }
    int match(const Mat& d,const Points& p,const unsigned char* q,int& best) const {
        int first=-1,second=256;
        best=256;
        for(int j=0;j<tables;++j){
            int h=head[buckets*j+key(q,j)];
            for(int depth=0;h && depth<44;++depth) {
                int i=h-1;
                h=links[i*tables+j];
                if(i==first)continue;
                int cost=distance(d.ptr(i),q);
                if(cost>=second)continue;
                bool distinct=first<0||std::abs(p[i].x-p[first].x)>.025||std::abs(p[i].y-p[first].y)>.025;
                if(cost<best){
                    if(distinct)second=best;
                    best=cost;first=i;
                } else if(distinct)second=cost;
            }
        }
        return best<65 && (best<.81*second || best<32)?first:-1;
    }
};
// A whole-card check for artwork with too few reliable corners for ORB.
// Keep brightness and contrast out of the comparison. Only accept a unique
// match, including its rotation, then refine from the original sensor pixels.
constexpr int thumbEdge=36;
Mat signature(const Mat& image){
    Mat thumb;
    cv::resize(image,thumb,{thumbEdge,thumbEdge},0,0,cv::INTER_AREA);
    cv::GaussianBlur(thumb,thumb,{3,3},.75);
    cv::Scalar m,s;cv::meanStdDev(thumb,m,s);
    if(s[0]<5.)return {};
    Mat a;thumb.convertTo(a,CV_32F,1./s[0],-m[0]/s[0]);
    cv::max(a,-2.6,a);cv::min(a,2.6,a);
    a-=cv::mean(a)[0];cv::normalize(a,a);
    return a;
}
// Band-pass response for a second pass when glare changes the contrast
// of the full image, or motion blur removes the sharpest features.
Mat band(const Mat& in){
    Mat base,detail;
    cv::GaussianBlur(in,detail,cv::Size(7,7),1.65);
    cv::blur(detail,base,cv::Size(21,21));
    Mat diff,spread;
    cv::absdiff(base,detail,diff);
    cv::blur(diff,spread,cv::Size(13,13));
    for(int j=0;j<in.rows;j++){
        uchar *q=detail.ptr<uchar>(j);
        const uchar *m=base.ptr<uchar>(j),*s=spread.ptr<uchar>(j);
        for(int i=0;i<in.cols;++i)
            q[i]=cv::saturate_cast<uchar>(128+28*(int(q[i])-m[i])/(int(s[i])+4));
    }
    return detail;
}
struct Face {
    int id=0;
    float aspect=1;
    Mat descriptors,patch,thumb,little;
    Points locations,anchors,coords,outline;
    std::vector<Mat> pyramid,soft;
    SearchIndex index;
    double mean=0,contrast=0;
    Face(int tag,const Mat& im):id(tag),aspect(float(im.cols)/im.rows) {
        thumb=signature(im);
        little=atSize(im,62);
        cv::GaussianBlur(little,little,{5,5},1.15);
        auto orb=cv::ORB::create(415,1.25f,5,8,0,2,cv::ORB::HARRIS_SCORE,31,7);
        // Synthetic affine views account for horizontal, vertical and diagonal foreshortening.
        for(auto view:std::initializer_list<cv::Vec3f>{{130,1,0},{166,1,0},{280,1,0},{470,1,0},
                  {340,.56f,0},{346,.55f,90},{360,.47f,42},{360,.47f,-42},
                  {455,.34f,0},{462,.34f,90},{228,.42f,0},{228,.42f,90}}) {
            Mat a=atSize(im,int(view[0]));
            double angle=view[2]*CV_PI/180.,u=std::cos(angle),v=std::sin(angle),k=view[1];
            auto size=a.size();
            cv::Matx23d inv(1,0,0,0,1,0);
            Mat mask;
            if(k!=1) {
                int width=cvRound(k*(std::abs(u)*size.width+std::abs(v)*size.height));
                int height=cvRound(std::abs(v)*size.width+std::abs(u)*size.height);
                if(width<36 || height<36)continue;
                cv::Matx23d A(k*u,k*v,.5*(width-1-k*(u*(size.width-1)+v*(size.height-1))),
                             -v,u,.5*(height-1+v*(size.width-1)-u*(size.height-1)));
                Mat tilted;
                cv::warpAffine(a,tilted,A,{width,height},cv::INTER_LINEAR,cv::BORDER_REPLICATE);
                if(std::abs(u*v)>.001) {
                    Mat src(size,CV_8UC1,cv::Scalar(255));
                    cv::warpAffine(src,mask,A,{width,height},cv::INTER_NEAREST);
                    cv::erode(mask,mask,cv::getStructuringElement(cv::MORPH_RECT,{13,13}));
                }
                cv::invertAffineTransform(A,inv);
                a=tilted;
            }
            Keys keys;Mat d;
            orb->detectAndCompute(a,mask,keys,d);
            if(d.empty())continue;
            descriptors.push_back(d);
            for(auto& key:keys){
                auto p=inv*Vec3d(key.pt.x,key.pt.y,1);
                locations.emplace_back(float(((p[0]+.5)/size.width-.5)*aspect),float((p[1]+.5)/size.height-.5));
            }
        }
        index.build(descriptors);
        // A fixed, small canonical image makes the steady state independent
        // of both camera resolution and the size of the user's gallery.
        patch=atSize(im,184);
        cv::GaussianBlur(patch,patch,cv::Size(3,3),.62);
        cv::Scalar m,s;cv::meanStdDev(patch,m,s);mean=m[0];contrast=s[0];
        Mat safe(patch.size(),CV_8UC1,cv::Scalar(0));
        safe(cv::Rect(6,6,patch.cols-12,patch.rows-12)).setTo(255);
        Points points;
        cv::goodFeaturesToTrack(patch,points,200,.003,5,safe,5);
        int counts[24]={};
        for(auto p:points) {
            int col=int(p.x*4/patch.cols),row=int(p.y*6/patch.rows);
            if(counts[row*4+col]++>=4)continue;
            anchors.push_back(p);
            coords.emplace_back(((p.x+.5f)/patch.cols-.5f)*aspect,(p.y+.5f)/patch.rows-.5f);
            if(anchors.size()>=62)break;
        }
        outline={{-.5f,-.5f},{patch.cols-.5f,-.5f},{patch.cols-.5f,patch.rows-.5f},{-.5f,patch.rows-.5f}};
        cv::buildOpticalFlowPyramid(band(patch),soft,{17,17},2,true,cv::BORDER_REFLECT_101,cv::BORDER_CONSTANT,false);
        cv::buildOpticalFlowPyramid(patch,pyramid,{13,13},2,true,cv::BORDER_REFLECT_101,cv::BORDER_CONSTANT,false);
    }
};
// Check the proposed pose against the original artwork, including regions
// that did not produce correspondences. Tracking a few highlights or a
// repeated local pattern can give a plausible homography on the wrong plane.
struct Evidence {
    double tone=0,edge=0,local=0;
    int visible=0,hits=0,regions=0;
    bool reliable()const{
        if(visible<3||hits<3||regions<2)return false;
        if(regions==2 && visible>=10 && hits<=visible/2 && tone<.72)return false;
        double fraction=double(hits)/visible;
        // Similar light/dark regions alone cannot establish alignment. On
        // repetitive patterns a shift of one row can preserve almost all tone.
        if(edge<.25*tone && local<.54)return false;
        return (tone>.50 && edge>.30 && fraction>=.32) ||
               (local>.44 && edge>.20 && fraction>=.46) ||
               (tone>.72 && local>.49 && fraction>=.47);
    }
};
Evidence inspect(const Face& face,const Mat& image,const Points& q){
    const Mat& ref=face.little;
    const int w=ref.cols,h=ref.rows;
    if(w<12||h<12||q.size()!=4)return {};
    const cv::Point2f canonical[4]={{-.5f,-.5f},{w-.5f,-.5f},{w-.5f,h-.5f},{-.5f,h-.5f}};
    Mat observed;
    cv::warpPerspective(image,observed,cv::getPerspectiveTransform(canonical,q.data()),ref.size(),
        cv::INTER_LINEAR|cv::WARP_INVERSE_MAP,cv::BORDER_REPLICATE);
    cv::GaussianBlur(observed,observed,{5,5},1.08);
    struct Cell {
        double x=0,y=0,xx=0,yy=0,xy=0,aa=0,bb=0,ab=0,n=0;
        void add(const Cell& c){
            x+=c.x;y+=c.y;xx+=c.xx;yy+=c.yy;xy+=c.xy;
            aa+=c.aa;bb+=c.bb;ab+=c.ab;n+=c.n;
        }
        double varX() const{return xx-x*x/n;}
        double varY() const{return yy-y*y/n;}
        double corr() const{return (xy-x*y/n)/std::sqrt(std::max(1.,varX()*varY()));}
        double gradient() const{return ab/std::sqrt(std::max(1.,aa*bb));}
    } total;
    Evidence e;
    bool supported[4]={};
    for(int j=0;j<4;++j)for(int i=0;i<4;++i){
        Cell cell;
        int end=1+(i+1)*(w-2)/4;
        for(int v=1+j*(h-2)/4;v<1+(j+1)*(h-2)/4;++v){
            const auto *a=ref.ptr<uchar>(v),*b=observed.ptr<uchar>(v);
            const auto *up=ref.ptr<uchar>(v-1),*down=ref.ptr<uchar>(v+1);
            const auto *above=observed.ptr<uchar>(v-1),*below=observed.ptr<uchar>(v+1);
            for(int u=1+i*(w-2)/4;u<end;++u){
                int x=a[u],y=b[u],ax=a[u+1]-a[u-1],ay=down[u]-up[u],
                    bx=b[u+1]-b[u-1],by=below[u]-above[u];
                cell.x+=x;cell.y+=y;cell.xx+=x*x;cell.xy+=x*y;cell.yy+=y*y;
                cell.aa+=ax*ax+ay*ay;cell.bb+=bx*bx+by*by;cell.ab+=ax*bx+ay*by;
                ++cell.n;
            }
        }
        total.add(cell);
        if(cell.varX()<cell.n*10.)continue;
        ++e.visible;
        if(cell.varY()<cell.n*3.)continue;
        double quality=.55*cell.corr()+.45*cell.gradient();
        e.local+=quality;
        if(quality>.40){
            ++e.hits;supported[(j/2)*2+i/2]=true;
        }
    }
    e.tone=total.corr();e.edge=total.gradient();e.local/=std::max(1,e.visible);
    for(bool b:supported)e.regions+=b;
    return e;
}
struct Fit {
    int id=0;
    float aspect=1;
    Points src,dst,card,panel;
    Vec3d r{},t{};
    double score=0;
};
bool saneQuad(const Points& q,double minArea,double maxEdge) {
    if(q.size()!=4 || !cv::isContourConvex(q) || !(cv::contourArea(q,true)>minArea)) return false;
    double side[4];
    for(int i=0;i<4;++i) {
        side[i]=cv::norm(q[i]-q[(i+1)%4]);
        if(!(side[i]>23 && side[i]<maxEdge))return false;
    }
    for(int i=0;i<2;++i) if(std::max(side[i],side[i+2])>2.7*std::min(side[i],side[i+2])) return false;
    return true;
}

// Refit a physically plausible pose. Extrapolating an unconstrained homography
// over the full width of the floating screen amplifies sub-pixel corner noise.
bool fitPose(Fit& f,const Points& ref,const Points& frame,const Matx33d& camera,const Fit* prev,bool temporal=true) {
    const bool flow=prev!=nullptr;
    const int minimum=flow?7:9;
    if(int(ref.size())<minimum) return false;
    Mat mask;
    Mat H=cv::findHomography(ref,frame,flow?cv::RANSAC:cv::USAC_FAST,flow?2.6:3.4,mask,flow?65:440,.988);
    if(H.empty())return false;
    std::vector<cv::Point3f> object;
    for(size_t i=0;i<ref.size();++i) if(mask.ptr<unsigned char>()[i]) {
        f.src.push_back(ref[i]);f.dst.push_back(frame[i]);
        object.emplace_back(ref[i].x,ref[i].y,0.f);
    }
    if(int(f.src.size())<minimum || f.src.size()<ref.size()*(flow?.44:.125)) return false;
    double coverage=area(f.src)/f.aspect;
    if(coverage<(flow?.028:.043))return false;
    float half=f.aspect*.5f;
    Points physical={{-half,-.5f},{half,-.5f},{half,.5f},{-half,.5f}}, corners;
    cv::perspectiveTransform(physical,corners,H);
    double limit=std::max(camera(0,2),camera(1,2))*3.0;
    if(!saneQuad(corners,1900,limit))return false;
    if(!cv::solvePnP(object,f.dst,camera,cv::noArray(),f.r,f.t,false,cv::SOLVEPNP_ITERATIVE))return false;
    Matx33d R;
    cv::Rodrigues(f.r,R);
    // With a nearly planar front view, two different tilts may fit the
    // same feature points. The wrong branch can displace the far end of
    // the HUD by a card width even when the local reprojection looks good.
    if(temporal && prev && prev->t[2]>.19 && prev->card.size()==4){
        Matx33d prior;
        cv::Rodrigues(prev->r,prior);
        double change=cv::norm(R-prior);
        if(change>.18){
            Vec3d altR=prev->r,altT=f.t;
            if(cv::solvePnP(object,f.dst,camera,cv::noArray(),altR,altT,true,cv::SOLVEPNP_ITERATIVE)){
                Matx33d alt;cv::Rodrigues(altR,alt);
                double altChange=cv::norm(alt-prior);
                if(altChange+.08<change && alt(2,2)>.115 && altT[2]>.19){
                    auto error=[&](const Vec3d& r,const Vec3d& t){
                        Points observed;
                        cv::projectPoints(object,r,t,camera,cv::noArray(),observed);
                        return move(observed,f.dst);
                    };
                    double tolerance=std::min(.95,.0038*cv::norm(corners[0]-corners[3]));
                    if(error(altR,altT)<error(f.r,f.t)+tolerance){
                        R=alt;f.r=altR;f.t=altT;
                    }
                }
            }
        }
    }
    if(!(f.t[2]>.19 && R(2,2)>.115)) return false;
    auto project=[&](P p) {
        Vec3d pos=R*Vec3d(p.x,p.y,0)+f.t;
        if(!(pos[2]>.31*f.t[2]))return P(-1e6f,-1e6f);
        Vec3d v=camera*pos;
        return P(float(v[0]/v[2]),float(v[1]/v[2]));
    };
    for(auto p:physical) f.card.push_back(project(p));
    if(!saneQuad(f.card,1900,limit))return false;
    double scale=cv::norm(f.card[0]-f.card[3]);
    if(move(corners,f.card)>std::max(8.,scale*.088))return false;
    double e=0;
    for(size_t i=0;i<f.src.size();++i)e+=cv::norm(project(f.src[i])-f.dst[i]);
    e/=f.src.size();
    if(!(e<std::max(3.2,scale*.021)))return false;
    for(auto p:Points{{-24,-74},{220,-74},{220,74},{-24,74}})
        f.panel.push_back(project(P(half-.012f+(p.x+17)*.9f/138,p.y*.9f/138)));
    if(!saneQuad(f.panel,1200,limit*2.6))return false;
    f.score=f.src.size()*std::sqrt(coverage)/(1+e*.25);
    return true;
}
class Tracker {
    cv::Ptr<cv::ORB> live=cv::ORB::create(1360,1.23f,6,10,0,2,cv::ORB::FAST_SCORE,31,6);
    Mat previous,warped;
    cv::Rect crop;
    cv::Size sensor;
    Fit last;
    Points display,velocity,priorStep;
    double lastSeen=-1,dt=0,scale=1,scaleY=1;
    int roundRobin=0;
    bool valid=false;
    const Face* current(int id)const{
        for(auto& f:faces)if(f.id==id)return &f;
        return nullptr;
    }
    bool verified(const Mat& im,const Fit& fit)const{
        auto face=current(fit.id);
        return face && inspect(*face,im,fit.card).reliable();
    }
    // Re-anchor to the original reference on every frame. Warping just the
    // projected surface allows subpixel flow without any full-frame pyramids.
    bool direct(const Mat& im,const Matx33d& camera,double now,Fit& f,const Fit* prior=nullptr,bool soft=false,bool smear=false) {
        auto& priorFit=prior?*prior:last;
        auto face=current(priorFit.id);
        if(!face || face->anchors.size()<10)return false;
        Points guess=priorFit.card;
        if(!prior && velocity.size()==4 && dt>.001 && now>lastSeen) {
            float ratio=float(std::min(1.65,(now-lastSeen)/dt));
            for(int i=0;i<4;++i)guess[i]+=velocity[i]*ratio;
        }
        Mat H=cv::getPerspectiveTransform(face->outline,guess);
        cv::warpPerspective(im,warped,H,face->patch.size(),cv::INTER_LINEAR|cv::WARP_INVERSE_MAP,cv::BORDER_REPLICATE);
        cv::Scalar m,s;cv::meanStdDev(warped,m,s);
        if(s[0]<5.)return false;
        double gain=std::max(.60,std::min(1.65,face->contrast/s[0]));
        if(std::abs(m[0]-face->mean)>6 || std::abs(gain-1.)>.10)
            warped.convertTo(warped,CV_8U,gain,face->mean-m[0]*gain);
        Points next,obs,ref;
        std::vector<unsigned char> status;
        std::vector<float> errors;
        if(soft)warped=band(warped);
        int win=soft?17:13;
        std::vector<Mat> adapted;
        if(smear){
            // Estimate the weak gradient direction in rectified space. Simulate
            // exposure blur on the clean reference rather than sharpening noisy pixels.
            Mat gx,gy;
            cv::Sobel(warped,gx,CV_32F,1,0);cv::Sobel(warped,gy,CV_32F,0,1);
            double a=gx.dot(gx),b=gx.dot(gy),c=gy.dot(gy);
            double strength=std::hypot(a-c,2*b)/(a+c+1);
            if(strength<.14)return false;
            double angle=.5*std::atan2(2*b,a-c)+CV_PI*.5;
            int radius=cvRound(std::min(12.,5.+strength*10));
            Mat kernel=Mat::zeros(2*radius+1,2*radius+1,CV_32F);
            cv::Point center(radius,radius),d(cvRound(radius*std::cos(angle)),cvRound(radius*std::sin(angle)));
            cv::line(kernel,center-d,center+d,cv::Scalar(1));
            kernel/=cv::sum(kernel)[0];
            Mat blurred;
            cv::filter2D(face->patch,blurred,-1,kernel);
            cv::buildOpticalFlowPyramid(band(blurred),adapted,{win,win},2,true,cv::BORDER_REFLECT_101,cv::BORDER_CONSTANT,false);
        }
        cv::calcOpticalFlowPyrLK(smear?adapted:soft?face->soft:face->pyramid,warped,face->anchors,next,status,errors,{win,win},2,
            cv::TermCriteria(cv::TermCriteria::COUNT|cv::TermCriteria::EPS,10,.05));
        for(size_t i=0;i<next.size();++i) {
            P p=next[i];
            if(!status[i] || errors[i]>26 || cv::norm(p-face->anchors[i])>29)continue;
            ref.push_back(face->coords[i]);obs.push_back(p);
        }
        if(obs.size()<std::max<size_t>(9,next.size()/(soft?6:4)))return false;
        cv::perspectiveTransform(obs,obs,H);
        f.id=priorFit.id;f.aspect=priorFit.aspect;
        // An initial search result is a fitting seed, not an observation from
        // a previous frame. It must not bias the first refined pose.
        bool temporal=valid && last.id==priorFit.id && now>lastSeen;
        return fitPose(f,ref,obs,camera,&priorFit,temporal) && verified(im,f);
    }
    // Sudden jumps outside the predicted patch use one local pyramid before
    // falling back to recognition. Its area is limited to the previous card.
    bool follow(const Mat& im,const Matx33d& camera,Fit& f) {
        if(previous.empty() || last.dst.size()<8 || (crop & cv::Rect(0,0,im.cols,im.rows))!=crop)return false;
        Points prev,next;
        P origin(float(crop.x),float(crop.y));
        for(auto p:last.dst)prev.push_back(p-origin);
        std::vector<unsigned char> ok;
        std::vector<float> error;
        cv::calcOpticalFlowPyrLK(previous,im(crop),prev,next,ok,error,{17,17},3,
            cv::TermCriteria(cv::TermCriteria::COUNT|cv::TermCriteria::EPS,14,.05));
        Points ref,cur;
        for(size_t i=0;i<next.size();++i){
            P p=next[i];
            if(!ok[i] || error[i]>22 || p.x<3 || p.y<3 || p.x>=crop.width-3 || p.y>=crop.height-3) continue;
            ref.push_back(last.src[i]);cur.push_back(p+origin);
        }
        if(cur.size()<next.size()*.35)return false;
        f.id=last.id;f.aspect=last.aspect;
        return fitPose(f,ref,cur,camera,&last);
    }
    // Rescue a blurred or rapidly translated face in its own coordinate system.
    // Estimate translation at low resolution, then validate an affine alignment
    // against the registered artwork, never an accumulated copy of the last frame.
    bool relocate(const Mat& im,const Matx33d& camera,double now,Fit& out) {
        auto face=current(last.id);if(!face||face->little.empty())return false;
        double span=cv::norm(last.card[0]-last.card[3]);
        if(span<30 || now-lastSeen>.21)return false;
        const Mat& ref=face->little;
        const int w=ref.cols,h=ref.rows;
        Points box={{0,0},{float(w-1),0},{float(w-1),float(h-1)},{0,float(h-1)}};
        Points predicted=last.card;
        if(velocity.size()==4&&dt>.001){
            double lead=std::min(1.55,(now-lastSeen)/dt);
            for(int i=0;i<4;i++)predicted[i]+=velocity[i]*lead;
        }
        if(!saneQuad(predicted,1200,std::max(im.cols,im.rows)*1.4))predicted=last.card;
        auto H=cv::getPerspectiveTransform(box,predicted);
        Matx33d offset(1,0,-w,0,1,-h,0,0,1);
        Mat scan;
        cv::warpPerspective(im,scan,H*offset,{3*w,3*h},cv::INTER_LINEAR|cv::WARP_INVERSE_MAP,cv::BORDER_REPLICATE);
        cv::GaussianBlur(scan,scan,{5,5},1.15);
        if(!scan.isContinuous())return false;
        int cx=std::max(2,w/10),cy=std::max(2,h/10);
        cv::Rect mid(cx,cy,w-cx*2,h-cy*2);
        Mat target=ref(mid),result;
        cv::matchTemplate(scan,target,result,cv::TM_CCOEFF_NORMED);
        double peak=0;cv::Point best;
        cv::minMaxLoc(result,nullptr,&peak,nullptr,&best);
        if(!std::isfinite(peak))return false;
        if(peak<.55){
            Mat aux=band(ref),other;
            cv::matchTemplate(band(scan),aux(mid),other,cv::TM_CCOEFF_NORMED);
            result=result*.45+other*.55;
            cv::minMaxLoc(result,nullptr,&peak,nullptr,&best);
        }
        if(peak<.27)return false;
        int x=best.x-cx,y=best.y-cy;
        int ox=std::max(0,std::min(2*w,x)),oy=std::max(0,std::min(2*h,y));
        if(std::abs(x-ox)>4||std::abs(y-oy)>4)return false;
        Matx33d shift(1,0,ox-w,0,1,oy-h,0,0,1);
        Mat roi=scan(cv::Rect(ox,oy,w,h));
        if(peak>.32){
            Fit coarse=last,detail;
            cv::perspectiveTransform(box,coarse.card,H*shift);
            if(direct(im,camera,now,detail,&coarse,true)){out=std::move(detail);return true;}
        }
        Mat affine=Mat::eye(2,3,CV_32F);
        double ecc;
        try{
            ecc=cv::findTransformECC(ref,roi,affine,cv::MOTION_AFFINE,
                cv::TermCriteria(cv::TermCriteria::COUNT|cv::TermCriteria::EPS,12,.0006),cv::noArray(),3);
        }catch(const cv::Exception&){return false;}
        if(!std::isfinite(ecc)||ecc<.56)return false;
        float *a=affine.ptr<float>();
        if(a[0]<.57||a[4]<.57||a[0]>1.55||a[4]>1.55||std::abs(a[1])>.62||std::abs(a[3])>.62)return false;
        Matx33d tweak(a[0],a[1],a[2],a[3],a[4],a[5],0,0,1);
        Mat corrected=H*shift*tweak;
        Fit seed=last;
        cv::perspectiveTransform(box,seed.card,corrected);
        if(!saneQuad(seed.card,1500,std::max(im.cols,im.rows)*1.4))return false;
        Fit finer;
        if(direct(im,camera,now,finer,&seed)){out=std::move(finer);return true;}
        finer=Fit();
        if(direct(im,camera,now,finer,&seed,true)){out=std::move(finer);return true;}
        if(ecc<.75)return false;
        Points coords,raw,aligned;
        for(int j=0;j<4;++j)for(int i=0;i<5;++i){
            coords.emplace_back((i*.2f-.4f)*face->aspect,j*.26f-.39f);
            raw.emplace_back((i*.2f+.1f)*(w-1),(j*.26f+.11f)*(h-1));
        }
        cv::perspectiveTransform(raw,aligned,corrected);
        Fit fit;fit.id=face->id;fit.aspect=face->aspect;
        if(!fitPose(fit,coords,aligned,camera,&last)||!verified(im,fit))return false;
        out=std::move(fit);return true;
    }

    bool byOutline(const Mat& image,const Matx33d& camera,Fit& result) {
        Mat scaled=atSize(image,std::min(704,std::max(image.cols,image.rows)));
        cv::GaussianBlur(scaled,scaled,{3,3},.83);
        double factor=double(image.cols)/scaled.cols;
        Mat edges,binary;
        cv::Canny(scaled,edges,28,72);
        cv::morphologyEx(edges,edges,cv::MORPH_CLOSE,cv::getStructuringElement(cv::MORPH_RECT,{3,3}));
        int tested=0;
        const float n=thumbEdge;
        const Points box={{-.5f,-.5f},{n-.5f,-.5f},{n-.5f,n-.5f},{-.5f,n-.5f}};
        // Keep work bounded on cluttered tables.
        double baseline=cv::mean(scaled)[0];
        for(int pass=0;pass<7 && tested<18;++pass){
            if(pass==0)binary=edges;
            else{
                double offset=pass==1?-27:pass==2?27:pass==3?-55:pass==4?55:pass==5?-12:12;
                cv::threshold(scaled,binary,std::max(16.,std::min(239.,baseline+offset)),255,cv::THRESH_BINARY);
            }
            std::vector<std::vector<cv::Point>> contours;
            if(pass>0){
                cv::Mat element=cv::getStructuringElement(cv::MORPH_RECT,{5,5});
                cv::morphologyEx(binary,binary,pass%2?cv::MORPH_CLOSE:cv::MORPH_OPEN,element);
            }
            cv::findContours(binary,contours,cv::RETR_LIST,cv::CHAIN_APPROX_SIMPLE);
            for(auto& contour:contours){
                if(contour.size()<4||tested>=18)continue;
                double size=cv::contourArea(contour);
                if(size<1050||size>.88*scaled.total())continue;
                std::vector<cv::Point> hull,poly;
                cv::convexHull(contour,hull);
                if(cv::contourArea(hull)>size*1.35)continue;
                cv::approxPolyDP(hull,poly,.028*cv::arcLength(hull,true),true);
                if(poly.size()!=4 || cv::contourArea(poly)<.76*size)continue;
                Points quad;
                for(auto p:poly)quad.emplace_back(float((p.x+.5)*factor-.5),float((p.y+.5)*factor-.5));
                if(cv::contourArea(quad,true)<0)std::reverse(quad.begin(),quad.end());
                if(!saneQuad(quad,2000,std::max(image.cols,image.rows)*1.2))continue;
                ++tested;
                Mat small;
                cv::warpPerspective(scaled,small,cv::getPerspectiveTransform(quad,box)*
                    Matx33d(factor,0,(factor-1)*.5,0,factor,(factor-1)*.5,0,0,1),{thumbEdge,thumbEdge});
                Mat sig=signature(small);if(sig.empty())continue;
                double high=0,other=0;int rotation=0;
                const Face* chosen=nullptr;
                for(int r=0;r<4;r++){
                    for(auto& face:faces){
                        if(face.thumb.empty())continue;
                        double score=face.thumb.dot(sig);
                        if(score>high){other=high;high=score;chosen=&face;rotation=r;}
                        else if(score>other)other=score;
                    }
                    cv::rotate(sig,sig,cv::ROTATE_90_COUNTERCLOCKWISE);
                }
                if(!chosen || high<.74 || high-other<.065)continue;
                std::rotate(quad.begin(),quad.begin()+rotation,quad.end());
                Fit attempt;attempt.id=chosen->id;attempt.aspect=chosen->aspect;
                float a=chosen->aspect*.5f;
                Points src={{-a,-.5f},{a,-.5f},{a,.5f},{-a,.5f}}, points,seen;
                auto H=cv::getPerspectiveTransform(src,quad);
                for(int j=0;j<4;j++)for(int k=0;k<4;k++)points.emplace_back((k/3.f-.5f)*2*a,j/3.f-.5f);
                cv::perspectiveTransform(points,seen,H);
                if(!fitPose(attempt,points,seen,camera,nullptr))continue;
                Fit refined;
                if(direct(image,camera,0,refined,&attempt)){
                    result=std::move(refined);return true;
                }
                if(high<.84 || !verified(image,attempt))continue;
                result=std::move(attempt);return true;
            }
        }
        return false;
    }
    // Near-frontal artwork can have a few correct matches in one narrow
    // strip. Use them only to seed a similarity, never to declare a lock.
    bool fromSimilarity(const Mat& image,const Matx33d& camera,const Face& face,
                        const Points& source,const Points& dest,Fit& best) {
        if(source.size()<6)return false;
        Mat inliers;
        Mat affine=cv::estimateAffinePartial2D(source,dest,inliers,cv::RANSAC,4.5,130,.98,5);
        if(affine.empty()||cv::countNonZero(inliers)<5)return false;
        Fit seed;seed.id=face.id;seed.aspect=face.aspect;
        float a=face.aspect*.5f;
        Points box={{-a,-.5f},{a,-.5f},{a,.5f},{-a,.5f}};
        cv::transform(box,seed.card,affine);
        if(!saneQuad(seed.card,1900,std::max(image.cols,image.rows)*1.4))return false;
        Fit pose;
        if(!direct(image,camera,0,pose,&seed)){
            pose=Fit();
            if(!direct(image,camera,0,pose,&seed,true))return false;
        }
        best=std::move(pose);return true;
    }
    // Some prints (a single logo on a clear object, for example) have
    // distinctive silhouettes but few repeatable ORB corners. Limit a global
    // thumbnail search to one reference and a few scales per lost frame.
    unsigned scanCursor=0;
    static Mat detailMap(const Mat& image){
        Mat smooth,mean,detail,energy;
        cv::GaussianBlur(image,smooth,{5,5},1.1);
        smooth.convertTo(smooth,CV_32F);
        cv::blur(smooth,mean,{13,13});
        detail=smooth-mean;
        cv::blur(cv::abs(detail),energy,{9,9});
        cv::divide(detail,energy+4.,detail);
        cv::max(detail,-2.5,detail);cv::min(detail,2.5,detail);
        return detail;
    }
    bool byTexture(const Mat& im,const Matx33d& camera,Fit& best){
        const unsigned turn=scanCursor++;
        const Face& face=faces[turn%faces.size()];
        if(face.anchors.size()<10)return false;
        Mat reduced=atSize(im,256);
        Mat field=detailMap(reduced);
        double sx=double(im.cols)/field.cols,sy=double(im.rows)/field.rows;
        // Cycle through upright scales first. On the remaining passes
        // allow a little camera roll without blocking a full frame on it.
        constexpr int sizes[]={40,82,26, 32,64,103, 50,128,70, 42,88,60};
        int pass=int(turn/faces.size()%5);
        int group=std::min(3,pass);
        double angle=pass==3?11.:pass==4?-11.:0.;
        double bestScore=0;
        Fit seed;seed.id=face.id;seed.aspect=face.aspect;
        for(int k=0;k<3;++k){
            int span=sizes[3*group+k];
            Mat sample=atSize(face.patch,span);
            int w=sample.cols,h=sample.rows;
            if(w>field.cols||h>field.rows||std::min(w,h)<18)continue;
            int p=std::max(1,cvRound(std::min(w,h)*.08));
            Mat normalized=detailMap(sample),scores;
            Mat rotation;
            if(angle){
                rotation=cv::getRotationMatrix2D(P((w-1)*.5f,(h-1)*.5f),angle,1.);
                Mat tilted;
                cv::warpAffine(normalized,tilted,rotation,normalized.size());
                normalized=tilted;
            }
            cv::matchTemplate(field,normalized(cv::Rect(p,p,w-2*p,h-2*p)),scores,cv::TM_CCOEFF_NORMED);
            double peak;
            cv::Point loc;
            cv::minMaxLoc(scores,nullptr,&peak,nullptr,&loc);
            // Small windows give higher accidental peaks.
            double rank=peak*std::min(1.,span/57.);
            if(peak<.35||rank<std::max(.285,bestScore))continue;
            bestScore=rank;
            seed.card={{-.5f,-.5f},{w-.5f,-.5f},{w-.5f,h-.5f},{-.5f,h-.5f}};
            if(angle)cv::transform(seed.card,seed.card,rotation);
            for(auto& pt:seed.card){
                pt.x=float((loc.x-p+pt.x+.5)*sx-.5);
                pt.y=float((loc.y-p+pt.y+.5)*sy-.5);
            }
        }
        if(seed.card.empty())return false;
        Fit pose;
        if(!direct(im,camera,0,pose,&seed)){
            pose=Fit();
            if(!direct(im,camera,0,pose,&seed,true))return false;
        }
        best=std::move(pose);
        return true;
    }
    bool acquire(const Mat& im,const Matx33d& camera,Fit& best) {
        Mat d;Keys k;
        live->detectAndCompute(im,cv::noArray(),k,d);
        if(d.rows<11)return byOutline(im,camera,best) || byTexture(im,camera,best);
        struct Candidate {
            size_t index=0;
            Points ref,cur;
            int count=0;
        };
        size_t budget=std::min<size_t>(faces.size(),6);
        std::vector<Candidate> choices;
        for(size_t n=0;n<budget;++n) {
            size_t j=(roundRobin+n)%faces.size();
            const auto& face=faces[j];
            Candidate c;c.index=j;
            for(int qi=0;qi<d.rows;++qi) {
                int distance;
                int i=face.index.match(face.descriptors,face.locations,d.ptr(qi),distance);
                if(i<0)continue;
                c.ref.push_back(face.locations[i]);c.cur.push_back(k[qi].pt);
                c.count+=distance<43?3:1;
            }
            if(c.ref.size()>=6)choices.push_back(std::move(c));
        }
        roundRobin=int((roundRobin+budget)%faces.size());
        std::sort(choices.begin(),choices.end(),[](const Candidate& a,const Candidate& b){return a.count>b.count;});
        for(auto& c:choices) {
            const auto& face=faces[c.index];
            Fit trial;trial.id=face.id;trial.aspect=face.aspect;
            if(fitPose(trial,c.ref,c.cur,camera,nullptr) && trial.score>best.score && verified(im,trial))
                best=std::move(trial);
            if(best.score>=8)break;
        }
        // The measured physical contour is a stronger perspective cue than
        // a similarity seeded by features concentrated along a single edge.
        if(best.id>0 || byOutline(im,camera,best))return true;
        {
            int tries=0;
            for(auto& c:choices){
                if(++tries>3)break;
                if(fromSimilarity(im,camera,faces[c.index],c.ref,c.cur,best))return true;
            }
        }
        return byTexture(im,camera,best);
    }
    static void thin(Fit& f) {
        if(f.src.size()<=68)return;
        int counts[35]={};
        Points src,dst;
        for(size_t i=0;i<f.src.size();++i) {
            auto p=f.src[i];
            int gx=std::max(0,std::min(4,int((p.x/f.aspect+.5f)*5)));
            int gy=std::max(0,std::min(6,int((p.y+.5f)*7)));
            if(counts[gy*5+gx]++>=3)continue;
            src.push_back(p);dst.push_back(f.dst[i]);
        }
        if(src.size()>=12){f.src.swap(src);f.dst.swap(dst);}
    }
public:
    std::vector<Face> faces;
    int card(float *xy) const {
        if(!valid || !xy || last.card.size()!=4)return 0;
        for(int i=0;i<4;++i) {
            xy[i*2]=float(last.card[i].x*scale);
            xy[i*2+1]=float(last.card[i].y*scaleY);
        }
        return 1;
    }
    int track(Mat input,double focal,double now,float* out) {
        if(faces.empty())return 0;
        if(sensor!=input.size() || now<=lastSeen || now-lastSeen>.21) {
            valid=false;last=Fit();sensor=input.size();
            previous.release();velocity.clear();priorStep.clear();dt=0;
        }
        int longest=std::max(input.cols,input.rows);
        Mat im=longest>1280?atSize(input,1280):input;
        scale=double(input.cols)/im.cols;
        scaleY=double(input.rows)/im.rows;
        if(!std::isfinite(focal)||focal<100)focal=longest*.8;
        Matx33d camera(focal/scale,0,im.cols*.5,0,focal/scale,im.rows*.5,0,0,1);
        Fit fit;
        bool locked=valid && direct(im,camera,now,fit);
        if(!locked && valid) {
            fit=Fit();locked=follow(im,camera,fit);
            if(locked){
                Fit refined;
                if(direct(im,camera,now,refined,&fit))fit=std::move(refined);
                else locked=verified(im,fit);
            }
        }
        if(!locked && valid) {
            fit=Fit();locked=direct(im,camera,now,fit,nullptr,true);
        }
        if(!locked && valid && priorStep.size()==4 && dt>.001 && now>lastSeen) {
            // On a sharp turn also try the last measured speed without acceleration.
            float ratio=float(std::min(1.65,(now-lastSeen)/dt));
            Fit seed=last;
            double adjustment=0;
            for(int i=0;i<4;++i){
                seed.card[i]+=priorStep[i]*(.85f*ratio);
                adjustment+=cv::norm(velocity[i]-priorStep[i]*.85f);
            }
            if(adjustment>3){
                fit=Fit();locked=direct(im,camera,now,fit,&seed,true);
            }
        }
        if(!locked && valid)locked=relocate(im,camera,now,fit);
        if(!locked && valid && dt>.001 && now-lastSeen<.1) {
            fit=Fit();locked=direct(im,camera,now,fit,nullptr,true,true);
        }
        if(!locked) {
            fit=Fit();
            locked=acquire(im,camera,fit);
            if(locked){
                thin(fit);
                Fit refined;
                if(direct(im,camera,now,refined,&fit))fit=std::move(refined);
            }
        }
        if(locked) {
            bool continuous=valid && fit.id==last.id && !display.empty() && now-lastSeen<.55;
            if(continuous) {
                double d=move(fit.card,last.card);
                double h=cv::norm(fit.card[0]-fit.card[3]);
                float mix=float(std::min(1.,.23+76.0*d/h));
                // Use a bounded acceleration term only at matching frame rates.
                double step=now-lastSeen;
                bool extrapolate=priorStep.size()==4 && dt>.001 && step>.65*dt && step<1.45*dt;
                velocity.resize(4);priorStep.resize(4);
                for(int i=0;i<4;++i) {
                    P delta=fit.card[i]-last.card[i];
                    velocity[i]=delta*(d>h*.13?.975f:.85f);
                    if(extrapolate && d>h*.13){
                        P accel=delta-priorStep[i]*float(step/dt);
                        velocity[i]+=accel*float(std::min(.71,d*.32/(cv::norm(accel)+.01)));
                    }
                    priorStep[i]=delta;
                    float amount=(i==0||i==3)?std::min(1.f,mix+.18f):mix;
                    display[i]+=(fit.panel[i]-display[i])*amount;
                }
                dt=step;
            } else {display=fit.panel;velocity.clear();priorStep.clear();dt=0;}
            crop=cv::boundingRect(fit.card);
            int pad=std::max(38,std::min(135,std::max(crop.width,crop.height)/3));
            crop=(crop+cv::Size(2*pad,2*pad)-cv::Point(pad,pad))&cv::Rect(0,0,im.cols,im.rows);
            if(!crop.empty())im(crop).copyTo(previous);
            last=std::move(fit);lastSeen=now;out[8]=1;
        } else {
            previous.release();
            double gap=now-lastSeen;
            if(last.id==0 || !(gap>=0 && gap<.16)) {
                last=Fit();display.clear();valid=false;return 0;
            }
            out[8]=float(1-gap/.16);
        }
        valid=locked || last.id>0;
        for(int i=0;i<4;++i){
            out[2*i]=float(display[i].x*scale);
            out[2*i+1]=float(display[i].y*scaleY);
        }
        return (last.id<<4)|(locked?8:4);
    }
};

// Fit the straight middle of each edge, ignoring rounded card corners.
void straighten(Points& q,const Mat& edges) {
    P start[4],dir[4];
    for(int i=0;i<4;++i) {
        P d=q[(i+1)%4]-q[i];
        float length=float(cv::norm(d));
        P tangent=d*(1.f/length),normal(-tangent.y,tangent.x);
        int range=std::min(26,std::max(5,int(length*.072f)));
        Points hits;
        for(int j=0;j<48;++j) {
            P base=q[i]+d*(.13f+.74f*j/47.f);
            for(int k=0;k<=2*range;++k){
                P p=base+normal*float(k%2?-(k+1)/2:k/2);
                int x=cvRound(p.x),y=cvRound(p.y);
                if(x<1||y<1||x>=edges.cols-1||y>=edges.rows-1)continue;
                if(edges.at<unsigned char>(y,x)) {hits.emplace_back(float(x),float(y));break;}
            }
        }
        start[i]=q[i];dir[i]=tangent;
        if(hits.size()<16)continue;
        cv::Vec4f l;
        cv::fitLine(hits,l,cv::DIST_HUBER,0,.01,.01);
        P u(l[0],l[1]),v(l[2],l[3]);
        if(std::abs(u.dot(tangent))<.967)continue;
        int support=0;
        for(auto p:hits) if(std::abs(u.cross(p-v))<2)++support;
        if(support<14)continue;
        start[i]=v;dir[i]=u;
    }
    Points aligned=q;
    for(int i=0;i<4;++i) {
        int j=(i+3)%4;
        double den=dir[i].cross(dir[j]);
        if(std::abs(den)<.45)continue;
        P p=start[i]+dir[i]*float((start[j]-start[i]).cross(dir[j])/den);
        if(p.x<0||p.x>=edges.cols||p.y<0||p.y>=edges.rows)continue;
        if(cv::norm(p-q[i])<.14*cv::norm(q[(i+1)%4]-q[j]))aligned[i]=p;
    }
    if(cv::isContourConvex(aligned))q.swap(aligned);
}

// Registration initializer. Compare edge and colour segmentations, then expose
// editable corners to the user. A weak candidate should yield the manual inset.
bool corners(const Mat& rgba,float* xy) {
    Mat small=atSize(rgba,std::min(840,std::max(rgba.cols,rgba.rows)));
    Mat gray,rgb,hsv,sat;
    cv::cvtColor(small,gray,cv::COLOR_RGBA2GRAY);
    cv::cvtColor(small,rgb,cv::COLOR_RGBA2RGB);
    cv::cvtColor(rgb,hsv,cv::COLOR_RGB2HSV);
    cv::extractChannel(hsv,sat,1);
    std::vector<Mat> layers;
    for(Mat channel:{gray,sat}){
        Mat blur,binary,edges;
        cv::GaussianBlur(channel,blur,cv::Size(5,5),1.1);
        cv::threshold(blur,binary,0,255,cv::THRESH_BINARY|cv::THRESH_OTSU);
        cv::Canny(blur,edges,36,96);
        cv::morphologyEx(edges,edges,cv::MORPH_CLOSE,cv::getStructuringElement(cv::MORPH_RECT,{7,7}));
        layers.push_back(edges);layers.push_back(binary);
    }
    for(int level:{72,120,152,197}) {
        Mat binary;
        cv::threshold(gray,binary,level,255,cv::THRESH_BINARY);
        layers.push_back(binary);
    }
    P center(gray.cols*.5f,gray.rows*.5f);
    double highest=0;
    Points winner;
    for(auto& binary:layers) {
        std::vector<std::vector<cv::Point>> contours;
        cv::findContours(binary,contours,cv::RETR_LIST,cv::CHAIN_APPROX_SIMPLE);
        for(auto& contour:contours) {
            if(contour.size()<4 || cv::contourArea(contour)<.043*gray.total())continue;
            std::vector<cv::Point> hull;
            cv::convexHull(contour,hull);
            double per=cv::arcLength(hull,true);
            for(double epsilon:{.015,.031,.048}) {
                std::vector<cv::Point> approx;
                cv::approxPolyDP(hull,approx,epsilon*per,true);
                if(approx.size()!=4)continue;
                Points q;
                for(auto p:approx)q.emplace_back(float(p.x),float(p.y));
                if(cv::contourArea(q,true)<0)std::reverse(q.begin(),q.end());
                if(!saneQuad(q,.045*gray.total(),2.*std::max(gray.cols,gray.rows)))continue;
                double fraction=cv::contourArea(q)/gray.total(),skew=0,shortest=1e5,longest=0;
                int borders=0;P centroid(0,0);
                for(int i=0;i<4;++i){
                    P p=q[i],a=q[(i+1)%4]-p,b=q[(i+3)%4]-p;
                    if(p.x<2||p.y<2||p.x>=gray.cols-2||p.y>=gray.rows-2)++borders;
                    double l=cv::norm(a);
                    shortest=std::min(shortest,l);longest=std::max(longest,l);
                    skew=std::max(skew,std::abs(a.dot(b))/(l*cv::norm(b)));
                    centroid+=p*.25f;
                }
                if(fraction>.95 || borders>1 || shortest<.23*longest || skew>.64)continue;
                double score=fraction*(1-.80*skew)*(1-.55*cv::norm(centroid-center)/cv::norm(center));
                if(borders)score*=.36;
                if(score>highest){winner=q;highest=score;}
                break;
            }
        }
    }
    if(winner.empty()) return false;
    Mat edges,blur;
    cv::GaussianBlur(gray,blur,cv::Size(5,5),.9);
    cv::Canny(blur,edges,17,40);
    straighten(winner,edges);
    auto first=std::min_element(winner.begin(),winner.end(),[](P a,P b){return a.x+a.y<b.x+b.y;});
    std::rotate(winner.begin(),first,winner.end());
    for(int i=0;i<4;++i){
        xy[2*i]=winner[i].x*rgba.cols/gray.cols;
        xy[2*i+1]=winner[i].y*rgba.rows/gray.rows;
    }
    return true;
}
} // namespace

extern "C" {
void* art_create() {
    try {
        static const bool initialized=[] {cv::setNumThreads(2);return true;}();
        (void)initialized;
        return new Tracker();
    }catch(...){return nullptr;}
}
void art_destroy(void *ctx) {
    try {delete static_cast<Tracker*>(ctx);}catch(...){}
}
int art_add(void* ctx,const unsigned char* rgba,int w,int h,int stride,int faceID) {
    if(!ctx || faceID<=0 || faceID>0x07ffffff || !readable(rgba,w,h,stride))return 0;
    if(std::max(w,h)>8*std::min(w,h))return 0;
    try {
        auto* tracker=static_cast<Tracker*>(ctx);
        Face face(faceID,grayFrom(rgba,w,h,stride));
        if(face.descriptors.rows<30)return 0;
        for(auto& item:tracker->faces)if(item.id==faceID){item=std::move(face);return 1;}
        tracker->faces.push_back(std::move(face));return 1;
    }catch(...){return 0;}
}
int art_track(void* ctx,const unsigned char* gray,int w,int h,int stride,double focal,double timeSeconds,float* out9) {
    if(!out9)return 0;
    std::memset(out9,0,9*sizeof(float));
    if(!ctx || !gray || w<32 || h<32 || stride<w)return 0;
    try{
        return static_cast<Tracker*>(ctx)->track(Mat(h,w,CV_8UC1,const_cast<unsigned char*>(gray),stride),focal,timeSeconds,out9);
    }catch(...){return 0;}
}
int art_card(void* ctx,float* xy8) {
    if(!ctx || !xy8)return 0;
    try {return static_cast<Tracker*>(ctx)->card(xy8);}catch(...){return 0;}
}
int art_quality(const unsigned char* rgba,int w,int h,int stride) {
    if(!readable(rgba,w,h,stride))return 0;
    try{return quality(grayFrom(rgba,w,h,stride));}catch(...){return 0;}
}
int art_corners(const unsigned char* rgba,int w,int h,int stride,float* xy8) {
    if(!readable(rgba,w,h,stride)||!xy8)return 0;
    try{return corners(Mat(h,w,CV_8UC4,const_cast<unsigned char*>(rgba),stride),xy8)?1:0;}catch(...){return 0;}
}
}

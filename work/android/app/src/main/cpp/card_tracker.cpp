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
struct Face {
    int id=0;
    float aspect=1;
    Mat descriptors,patch;
    Points locations,anchors,coords,outline;
    std::vector<Mat> pyramid;
    SearchIndex index;
    double mean=0,contrast=0;
    Face(int tag,const Mat& im):id(tag),aspect(float(im.cols)/im.rows) {
        auto orb=cv::ORB::create(415,1.25f,5,8,0,2,cv::ORB::HARRIS_SCORE,31,7);
        // Synthetic affine views account for horizontal, vertical and diagonal foreshortening.
        for(auto view:std::initializer_list<cv::Vec3f>{{166,1,0},{280,1,0},{470,1,0},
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
        cv::buildOpticalFlowPyramid(patch,pyramid,{13,13},2,true,cv::BORDER_REFLECT_101,cv::BORDER_CONSTANT,false);
    }
};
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
bool fitPose(Fit& f,const Points& ref,const Points& frame,const Matx33d& camera,const Fit* prev) {
    const bool flow=prev!=nullptr;
    const int minimum=flow?7:9;
    if(int(ref.size())<minimum) return false;
    Mat mask;
    Mat H=cv::findHomography(ref,frame,cv::RANSAC,flow?2.6:3.4,mask,flow?65:440,.988);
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
    if(flow) {f.r=prev->r;f.t=prev->t;}
    if(!cv::solvePnP(object,f.dst,camera,cv::noArray(),f.r,f.t,flow,cv::SOLVEPNP_ITERATIVE))return false;
    Matx33d R;
    cv::Rodrigues(f.r,R);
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
    cv::Ptr<cv::ORB> live=cv::ORB::create(970,1.25f,5,11,0,2,cv::ORB::FAST_SCORE,31,8);
    Mat previous,warped;
    cv::Rect crop;
    cv::Size sensor;
    Fit last;
    Points display,velocity;
    double lastSeen=-1,dt=0,scale=1,scaleY=1;
    int roundRobin=0;
    bool valid=false;
    const Face* current(int id)const{
        for(auto& f:faces)if(f.id==id)return &f;
        return nullptr;
    }
    // Re-anchor to the original reference on every frame. Warping just the
    // projected surface allows subpixel flow without any full-frame pyramids.
    bool direct(const Mat& im,const Matx33d& camera,double now,Fit& f,const Fit* prior=nullptr) {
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
        cv::calcOpticalFlowPyrLK(face->pyramid,warped,face->anchors,next,status,errors,{13,13},2,
            cv::TermCriteria(cv::TermCriteria::COUNT|cv::TermCriteria::EPS,10,.05));
        for(size_t i=0;i<next.size();++i) {
            P p=next[i];
            if(!status[i] || errors[i]>26 || cv::norm(p-face->anchors[i])>29)continue;
            ref.push_back(face->coords[i]);obs.push_back(p);
        }
        if(obs.size()<std::max<size_t>(9,next.size()/4))return false;
        cv::perspectiveTransform(obs,obs,H);
        f.id=priorFit.id;f.aspect=priorFit.aspect;
        return fitPose(f,ref,obs,camera,&priorFit);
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
    bool acquire(const Mat& im,const Matx33d& camera,Fit& best) {
        Mat d;Keys k;
        live->detectAndCompute(im,cv::noArray(),k,d);
        if(d.rows<11)return false;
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
            if(c.ref.size()>=11)choices.push_back(std::move(c));
        }
        roundRobin=int((roundRobin+budget)%faces.size());
        std::sort(choices.begin(),choices.end(),[](const Candidate& a,const Candidate& b){return a.count>b.count;});
        for(auto& c:choices) {
            const auto& face=faces[c.index];
            Fit trial;trial.id=face.id;trial.aspect=face.aspect;
            if(fitPose(trial,c.ref,c.cur,camera,nullptr) && trial.score>best.score)
                best=std::move(trial);
            if(best.score>=8)break;
        }
        return best.id>0;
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
        if(sensor!=input.size()) {valid=false;last=Fit();sensor=input.size();}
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
            }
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
                float mix=float(std::min(1.,.15+56.0*d/h));
                velocity.resize(4);
                dt=now-lastSeen;
                for(int i=0;i<4;++i) {
                    velocity[i]=(fit.card[i]-last.card[i])*.85f;
                    float amount=(i==0||i==3)?std::min(1.f,mix+.18f):mix;
                    display[i]+=(fit.panel[i]-display[i])*amount;
                }
            } else {display=fit.panel;velocity.clear();dt=0;}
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
        valid=locked;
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

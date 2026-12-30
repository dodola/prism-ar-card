// Offline, single-index pointer for the OpenCV Zoo MediaPipe models.
// State belongs to the worker that owns the two nets. During a confirmed point,
// retain one grayscale frame for a short, bidirectionally checked optical flow.
#include <opencv2/core.hpp>
#include <opencv2/dnn.hpp>
#include <opencv2/imgproc.hpp>
#include <opencv2/video/tracking.hpp>

#include <algorithm>
#include <array>
#include <cmath>
#include <chrono>
#include <memory>
#include <vector>

namespace {
using cv::Mat;
using cv::Point2f;
using Palm = std::array<Point2f, 7>;
using Landmarks = std::array<Point2f, 21>;
using cv::dnn::Net;
constexpr int palmSide = 192;
constexpr int handSide = 224;
constexpr int anchorCount = 24 * 24 * 2 + 12 * 12 * 6;

inline float len(Point2f a) { return std::sqrt(a.dot(a)); }
inline bool finitePoint(Point2f a) {return std::isfinite(a.x) && std::isfinite(a.y);}

struct Proposal {
    Palm points;
    float size;
    float confidence;
};

Net readModel(const unsigned char *bytes, int count) {
    Net net = cv::dnn::readNetFromONNX(reinterpret_cast<const char*>(bytes), count);
    net.setPreferableBackend(cv::dnn::DNN_BACKEND_OPENCV);
    net.setPreferableTarget(cv::dnn::DNN_TARGET_CPU);
    return net;
}

// The two networks take RGB channels-last, not OpenCV's default blob format.
void run(Net& net, const Mat& rgb, const std::vector<cv::String>& names, std::vector<Mat>& dst, Mat& normalized) {
    const int shape[] = {1, rgb.rows, rgb.cols, 3};
    rgb.convertTo(normalized, CV_32F, 1.0f / 255);
    net.setInput(normalized.reshape(1, 4, shape));
    net.forward(dst, names);
}

bool extended(const Landmarks& points, int base, float palmLength) {
    Point2f a = points[base], b = points[base+1], c = points[base+2], d = points[base+3];
    float reach = len(d-a);
    // Test the index in its own frame so pointing sideways also works.
    return reach > .46f*palmLength &&
           reach > .87f*(len(b-a)+len(c-b)+len(d-c)) &&
           len(d-points[0]) > 1.10f*len(b-points[0]) &&
           (b-a).dot(d-b) > .55f*len(b-a)*len(d-b);
}

class Pointer {
    using Clock=std::chrono::steady_clock;
    Net palms, landmarks;
    const std::vector<cv::String> palmOutput{"Identity", "Identity_1"};
    const std::vector<cv::String> handOutput{"Identity", "Identity_1"};
    int remaining = 0;
    int lastW = 0, lastH = 0, lastRotation = 0;
    Palm tracked{};
    Mat palmTile, handTile, palmInput, handInput;
    Mat priorGray, gray;
    Landmarks prior{};
    std::vector<Mat> outputs;
    std::vector<Point2f> original, moved, back;
    std::vector<unsigned char> valid, reverse;
    std::vector<float> error, reverseError;
    Clock::time_point lastModel;
    float poseScore=0;
    int flowFrames=0;

    bool pointing(const Landmarks& points, const Mat& rgb, Point2f& tip) {
        const float length=len(points[0]-points[9]);
        if (length<10 || !extended(points,5,length)) return false;
        for (int i : {9,13,17}) if (extended(points,i,length)) return false;
        tip=points[8];
        if (tip.x<0 || tip.y<0 || tip.x>=rgb.cols || tip.y>=rgb.rows) return false;
        tracked={points[0],points[5],points[9],points[13],points[17],points[1],points[2]};
        prior=points;
        return true;
    }

    // Track *only* the space between two high-confidence landmark detections.
    // If motion, appearance or finger geometry is ambiguous, use the actual
    // network result from this frame. No extrapolated point may trigger dwell.
    bool flow(const Mat& rgb, Point2f& tip, float& confidence) {
        if (priorGray.empty() || poseScore<.9f || flowFrames>=2 ||
            Clock::now()-lastModel>std::chrono::milliseconds(110)) return false;
        cv::cvtColor(rgb,gray,cv::COLOR_RGB2GRAY);
        original.assign(prior.begin(),prior.end());
        const cv::Size patch(17,17);
        const cv::TermCriteria stop(cv::TermCriteria::COUNT|cv::TermCriteria::EPS,12,.025);
        cv::calcOpticalFlowPyrLK(priorGray,gray,original,moved,valid,error,patch,2,stop);
        cv::calcOpticalFlowPyrLK(gray,priorGray,moved,back,reverse,reverseError,patch,2,stop);
        const float length=len(prior[9]-prior[0]);
        const float maxMotion=std::min(58.f, .58f*length);
        Landmarks points;
        for (int i=0;i<21;++i) {
            if(!valid[i] || !reverse[i] || !finitePoint(moved[i]) ||
               !finitePoint(back[i]) || error[i]>14 || reverseError[i]>14 ||
               len(back[i]-prior[i])>1.6f || len(moved[i]-prior[i])>maxMotion)
                return false;
            points[i]=moved[i];
        }
        // Guard against a disappearing fingertip being matched to another edge.
        if (error[8]>9.f || len(back[8]-prior[8])>.95f) return false;
        for(int base : {5,9,13,17}) {
            float before=len(prior[base+3]-prior[base]), after=len(points[base+3]-points[base]);
            if (std::abs(before-after)>.12f*length) return false;
        }
        if (!pointing(points,rgb,tip)) return false;
        std::swap(priorGray,gray);
        ++flowFrames;
        confidence=poseScore;
        return true;
    }

    std::vector<Proposal> detect(const Mat& rgb) {
        const float ratio = float(palmSide)/std::max(rgb.cols, rgb.rows);
        const int w = std::max(1, cvRound(rgb.cols*ratio)), h = std::max(1, cvRound(rgb.rows*ratio));
        const int padX = (palmSide-w)/2, padY = (palmSide-h)/2;
        palmTile.create(palmSide,palmSide,CV_8UC3);
        palmTile.setTo(cv::Scalar::all(0));
        Mat target = palmTile(cv::Rect(padX, padY, w, h));
        cv::resize(rgb, target, target.size(), 0, 0, cv::INTER_LINEAR);
        auto& dst=outputs;
        run(palms, palmTile, palmOutput, dst, palmInput);
        if (dst.size()!=2 || dst[0].total()!=anchorCount*18 || dst[1].total()!=anchorCount) return {};
        const float *scores=dst[1].ptr<float>(), *boxes=dst[0].ptr<float>();
        std::vector<Proposal> found;
        for (int i=0; i<anchorCount; ++i) {
            const float score = scores[i];
            if (!std::isfinite(score) || score < .16f) continue; // logistic probability > 0.54
            // Anchors are packed cell by cell, 2 per fine cell and 6 per coarse cell.
            const bool fine = i < 1152;
            const int j = fine ? i/2 : (i-1152)/6;
            const int grid = fine ? 24 : 12;
            const float ax = ((j%grid)+.5f)*palmSide/grid - padX;
            const float ay = ((j/grid)+.5f)*palmSide/grid - padY;
            const float* b = boxes + 18*i;
            Proposal proposal;
            proposal.size = std::max(b[2], b[3])/ratio;
            if (!(proposal.size>12 && proposal.size<.95f*std::max(rgb.cols, rgb.rows))) continue;
            proposal.confidence=1.0f/(1.0f+std::exp(-score));
            bool valid=true;
            for (int k=0;k<7;++k) {
                proposal.points[k] = {(ax+b[4+k*2])/ratio,(ay+b[5+k*2])/ratio};
                if (!finitePoint(proposal.points[k])) valid=false;
            }
            if (valid) found.push_back(proposal);
        }
        std::sort(found.begin(), found.end(), [](const Proposal& a,const Proposal& b){
            return a.confidence>b.confidence;
        });
        return found;
    }

    bool locate(const Mat& rgb, const Palm& palm, Point2f& tip, float& confidence) {
        // Palm unit axes in display coordinates; the middle knuckle points up.
        const Point2f wrist = palm[0], towardsWrist = wrist-palm[2];
        const float distance = len(towardsWrist);
        if (distance<6 || !std::isfinite(distance)) return false;
        const Point2f y = towardsWrist*(1.0f/distance), x(y.y,-y.x);
        float left=0,right=0,top=0,bottom=0;
        for (auto point : palm) {
            Point2f d=point-wrist;
            left=std::min(left,x.dot(d));right=std::max(right,x.dot(d));
            top=std::min(top,y.dot(d));bottom=std::max(bottom,y.dot(d));
        }
        const float side=3.0f*std::max(right-left,bottom-top);
        if (!(side>30 && side<3.2f*std::max(rgb.cols,rgb.rows))) return false;
        const float k=side/handSide;
        const Point2f center=wrist+x*((left+right)*.5f)+y*((top+bottom)*.5f-.4f*(bottom-top));
        const Point2f start=center-(x+y)*(side*.5f);
        // Combine wrist rotation, recentering, crop and scale in one resample.
        const cv::Matx23f toFrame(x.x*k,y.x*k,start.x,x.y*k,y.y*k,start.y);
        cv::warpAffine(rgb,handTile,toFrame,cv::Size(handSide,handSide),cv::INTER_LINEAR|cv::WARP_INVERSE_MAP);
        auto& dst=outputs;
        run(landmarks, handTile, handOutput, dst, handInput);
        if (dst.size()!=2 || dst[0].total()!=63 || dst[1].total()!=1) return false;
        confidence=dst[1].ptr<float>()[0];
        if (!std::isfinite(confidence) || confidence<.80f || confidence>1.001f) return false;
        Landmarks points;
        const float *raw=dst[0].ptr<float>();
        for (int i=0;i<21;++i) {
            points[i]=start+x*(raw[3*i]*k)+y*(raw[3*i+1]*k);
            if (!finitePoint(points[i])) return false;
        }
        if(!pointing(points,rgb,tip)) return false;
        poseScore=confidence;
        flowFrames=0;
        cv::cvtColor(rgb,priorGray,cv::COLOR_RGB2GRAY);
        return true;
    }
public:
    Pointer(const unsigned char *palm, int palmSize, const unsigned char *hand, int handSize)
        : palms(readModel(palm,palmSize)), landmarks(readModel(hand,handSize)) {}
    bool find(const Mat& rgb, int rotation, Point2f& tip, float& confidence) {
        const bool reuse = rgb.cols==lastW && rgb.rows==lastH && lastRotation==rotation;
        lastW=rgb.cols; lastH=rgb.rows; lastRotation=rotation;
        // Time limit starts at image submission, never at the end of inference.
        auto stamp=Clock::now();
        if(reuse && flow(rgb,tip,confidence)) return true;
        lastModel=stamp;
        poseScore=0;
        if (reuse && remaining>0) {
            --remaining;
            Point2f oldTip=prior[8], oldKnuckle=prior[9];
            float reach=len(prior[0]-oldKnuckle);
            if (locate(rgb,tracked,tip,confidence)) {
                // A crop from an earlier hand can hallucinate an extended
                // finger after a sudden scene change. Reacquire the actual
                // palm before accepting large inter-frame displacements.
                if (confidence>=.90f && len(tip-oldTip)<.6f*reach &&
                    len(prior[9]-oldKnuckle)<.5f*reach) return true;
                poseScore=0;
            }
        }
        remaining=0;
        auto proposals = detect(rgb);
        const Proposal *first=nullptr;
        for (const auto& candidate : proposals) {
            // The other hand may be holding the card. Try up to two distinct palms.
            if (first && len(first->points[2]-candidate.points[2]) <
                    .56f*std::max(first->size,candidate.size)) continue;
            if (locate(rgb,candidate.points,tip,confidence)) {
                remaining=7;
                return true;
            }
            if (first) break;
            first=&candidate;
        }
        return false;
    }
};
} // namespace

extern "C" void* finger_create(const unsigned char* palm, int palmSize,
                               const unsigned char* hand, int handSize) {
    if (!palm || !hand || palmSize<=0 || handSize<=0) return nullptr;
    try { return new Pointer(palm,palmSize,hand,handSize); }
    catch (...) { return nullptr; }
}

extern "C" void finger_destroy(void* ctx) {
    try { delete static_cast<Pointer*>(ctx); } catch (...) {}
}

extern "C" int finger_find(void* ctx, const unsigned char* rgba, int w, int h,
                            int stride, int rotateCW, float* out3) {
    if (!out3) return 0;
    out3[0]=out3[1]=out3[2]=0;
    if (!ctx || !rgba || w<=0 || h<=0 || w>16384 || h>16384 || stride<w*4) return 0;
    try {
        Mat src(h,w,CV_8UC4,const_cast<unsigned char*>(rgba),stride), rgb, upright;
        cv::cvtColor(src,rgb,cv::COLOR_RGBA2RGB);
        int angle=(rotateCW%360+360)%360;
        if (angle==0) upright=rgb;
        else if (angle==90) cv::rotate(rgb,upright,cv::ROTATE_90_CLOCKWISE);
        else if (angle==180) cv::rotate(rgb,upright,cv::ROTATE_180);
        else if (angle==270) cv::rotate(rgb,upright,cv::ROTATE_90_COUNTERCLOCKWISE);
        else return 0;
        Point2f p;
        float confidence=0;
        if (!static_cast<Pointer*>(ctx)->find(upright,angle,p,confidence)) return 0;
        if (angle==90) p={p.y,h-1.f-p.x};
        else if (angle==180) p={w-1.f-p.x,h-1.f-p.y};
        else if (angle==270) p={w-1.f-p.y,p.x};
        if (p.x<0 || p.y<0 || p.x>=w || p.y>=h) return 0;
        out3[0]=p.x; out3[1]=p.y; out3[2]=confidence;
        return 1;
    } catch (...) { return 0; }
}

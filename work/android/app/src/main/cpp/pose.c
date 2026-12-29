/*
 * PRISM. Joint metric fit, projected into sensor coordinates in pixels.
 * All model coordinates below are mm from the midpoint of the label centres.
 * Positive x extends away from the grip and positive y points towards 03.
 */
#include <math.h>
#include <stdlib.h>
#include <string.h>
#include <float.h>
typedef struct { double r[3][3],t[3]; } Pose;
typedef struct {
    Pose last;
    double good, seen;
    int valid;
    float corners[16], rect[8];
} Track;
static const double corners[8][2]={
    {-12,-64},{12,-64},{12,-40},{-12,-40},
    {-12,40},{12,40},{12,64},{-12,64}
};
static const double pane[4][2]={{-24,-74},{220,-74},{220,74},{-24,74}};
void *create_track(void){return calloc(1,sizeof(Track));}
void free_track(void *p){free(p);}
static double norm2(double a,double b){return a*a+b*b;}
static double clamp(double x,double a,double b){return fmin(b,fmax(a,x));}
static void move(Pose *p,const double step[6]){
    double s=sqrt(norm2(step[0],step[1])+step[2]*step[2]);
    if(s>1e-10){
        double c=cos(s),d=sin(s),axis[3];
        for(int j=0;j<3;j++)axis[j]=step[j]/s;
        for(int col=0;col<3;col++){
            double a[3]={p->r[0][col],p->r[1][col],p->r[2][col]};
            double dot=a[0]*axis[0]+a[1]*axis[1]+a[2]*axis[2];
            for(int i=0;i<3;i++){
                int j=(i+1)%3,k=(i+2)%3;
                p->r[i][col]=a[i]*c+axis[i]*dot*(1-c)+(axis[j]*a[k]-axis[k]*a[j])*d;
            }
        }
    }
    for(int j=0;j<3;j++)p->t[j]+=step[3+j];
}
static void project(const Pose *p,const double xy[2],double *v){
    for(int i=0;i<3;i++)v[i]=xy[0]*p->r[i][0]+xy[1]*p->r[i][1]+p->t[i];
}
static int solve(double a[6][7],double *x){
    for(int i=0;i<6;i++){
        int m=i;
        for(int j=i+1;j<6;j++)if(fabs(a[j][i])>fabs(a[m][i]))m=j;
        if(fabs(a[m][i])<1e-12)return 0;
        for(int j=i;j<7;j++){double t=a[i][j];a[i][j]=a[m][j];a[m][j]=t;}
        double g=a[i][i];
        for(int j=i;j<7;j++)a[i][j]/=g;
        for(int k=0;k<6;k++)if(k!=i){
            g=a[k][i];for(int j=i;j<7;j++)a[k][j]-=g*a[i][j];
        }
    }
    for(int i=0;i<6;i++)x[i]=a[i][6];
    return 1;
}
// Reprojection Jacobian for a left incremental rotation about the board centre.
static double fit(Pose *p, const double obs[16],double f,int iter) {
    Pose best=*p;double lowest=DBL_MAX;
    for(int count=0;count<iter;count++){
        double sys[6][7]={{0}},err=0;
        for(int k=0;k<8;k++){
            double v[3];project(p,corners[k],v);
            if(v[2]<30)return DBL_MAX;
            double X=v[0]-p->t[0],Y=v[1]-p->t[1],Z=v[2]-p->t[2],g=f/v[2];
            for(int d=0;d<2;d++){
                double a=d?0:g,b=d?g:0,c=-v[d]*g/v[2];
                double J[6]={Y*c-Z*b,Z*a-X*c,X*b-Y*a,a,b,c};
                double r=obs[2*k+d]-v[d]*g;err+=r*r;
                for(int i=0;i<6;i++){
                    for(int j=0;j<6;j++)sys[i][j]+=J[i]*J[j];
                    sys[i][6]+=J[i]*r;
                }
            }
        }
        if(err<lowest){lowest=err;best=*p;}else if(count>3)break;
        if(err<1e-6)break;
        for(int i=0;i<6;i++)sys[i][i]+=sys[i][i]*.0003+1e-6;
        double step[6];if(!solve(sys,step)) break;
        double l=sqrt(norm2(step[0],step[1])+step[2]*step[2]);
        if(l>.4)for(int i=0;i<6;i++)step[i]*=.4/l;
        move(p,step);
    }
    *p=best;
    return lowest;
}
static double edge(const float *v,int a,int b){
    return hypot(v[2*a]-v[2*b],v[2*a+1]-v[2*b+1]);
}
// Only bridge a short occlusion. A surviving tag transports the last good
// plane via a 2D similarity. It cannot spawn or permanently anchor the HUD.
static int bridge(Track *s,const float *v,int mask,double now,float *out) {
    if(!s->valid)return 0;
    double gap=now-s->good;
    if(gap>.42 || now-s->seen>.14){s->valid=0;return 0;}
    memcpy(out,s->rect,8*sizeof(float));
    if(mask==1||mask==2){
        int k=(mask-1)*8;
        double ax=0,ay=0,bx=0,by=0,cc=0,ss=0,den=0;
        for(int i=k;i<k+8;i+=2){
            ax+=.25*s->corners[i];ay+=.25*s->corners[i+1];
            bx+=.25*v[i];by+=.25*v[i+1];
        }
        for(int i=k;i<k+8;i+=2){
            double x=s->corners[i]-ax,y=s->corners[i+1]-ay;
            cc+=x*(v[i]-bx)+y*(v[i+1]-by);ss+=x*(v[i+1]-by)-y*(v[i]-bx);den+=x*x+y*y;
        }
        if(den<64 || norm2(cc/den,ss/den)<.48 || norm2(cc/den,ss/den)>1.95)return 0;
        for(int i=0;i<8;i+=2){
            double x=s->rect[i]-ax,y=s->rect[i+1]-ay;
            out[i]=bx+(cc*x-ss*y)/den;out[i+1]=by+(ss*x+cc*y)/den;
        }
        s->seen=now;
        out[8]=(float)clamp((.42-gap)*6,0,1);
    }else out[8]=(float)clamp((.14-(now-s->seen))*12,0,1);
    return 1;
}
// Return 2 for metric lock, 1 for a brief bridge, 0 for acquisition.
int track_pair(void *state,const float *v,int mask,int width,int height,double f,double now,float *out) {
    Track *s=(Track*)state;
    memset(out,0,9*sizeof(float));
    if(mask!=3)return bridge(s,v,mask,now,out);
    double obs[16],cx=width*.5,cy=height*.5,dx=0,dy=0,x=0,y=0;
    for(int i=0;i<16;i+=2){
        obs[i]=v[i]-cx;obs[i+1]=v[i+1]-cy;
        x+=obs[i]*.125;y+=obs[i+1]*.125;
        dx+=obs[i]*(i<8?-.25:.25);dy+=obs[i+1]*(i<8?-.25:.25);
    }
    double d=hypot(dx,dy);
    double a=(edge(v,0,1)+edge(v,3,2)+edge(v,4,5)+edge(v,7,6))*.25;
    double b=(edge(v,0,3)+edge(v,1,2)+edge(v,4,7)+edge(v,5,6))*.25;
    // Refuse swapped, flipped, misaligned or unrelated prints.
    if(d<55 || a<13 || b<12 || d/b<3.15 || d/b>5.8 || a/b<.32 || a/b>2.9) return 0;
    for(int i=0;i<=8;i+=8){
        double dot=(v[i+6]-v[i])*dx+(v[i+7]-v[i+1])*dy;
        double det=(v[i+2]-v[i])*dy-(v[i+3]-v[i+1])*dx;
        if(dot<.35*b*d||det<.17*a*d)return 0;
    }
    int prev=s->valid&&(now-s->good<.22);
    double depth=104*f/d;
    Pose flat={{{dy/d,dx/d,0},{-dx/d,dy/d,0},{0,0,1}}, {x*depth/f,y*depth/f,depth}};
    Pose best=flat;double low=DBL_MAX,raw=DBL_MAX;
    // Try both tilt signs to resolve the planar pose ambiguity.
    for(int i=0;i<(prev?4:3);i++){
        Pose p=(i==3)?s->last:flat;
        if(i==1||i==2){
            double t=(i==1?.48:-.48);
            double start[6]={dx/d*t,dy/d*t,0,0,0,0};move(&p,start);
        }
        double e=fit(&p,obs,f,12);
        if(p.r[2][2]<.24 || p.t[2]<90||!isfinite(e))continue;
        double penalty=0;
        if(prev){
            for(int j=0;j<3;j++){
                double u=p.r[j][2]-s->last.r[j][2];penalty+=u*u;
            }
        }
        double score=e+fmin(penalty*72,28);
        if(score<low){low=score;raw=e;best=p;}
    }
    if(!isfinite(low)||raw>16*pow(fmax(2.35,b*.083),2))return bridge(s,v,0,now,out);
    // The near edge follows the markers immediately. Dampen orientation noise
    // on the long, unsupported end without slowing in-plane translations.
    if(prev){
        double diff=0;
        for(int i=0;i<16;i++)diff+=pow(v[i]-s->corners[i],2);
        double speed=sqrt(diff/8.)/b;
        double mix=clamp(.24+speed*4.8,.24,1);
        for(int col=0;col<2;col++)
            for(int j=0;j<3;j++)best.r[j][col]=mix*best.r[j][col]+(1-mix)*s->last.r[j][col];
        for(int j=0;j<3;j++){
            double t=clamp(.46+speed*14,.46,1);
            best.t[j]=t*best.t[j]+(1-t)*s->last.t[j];
        }
    }
    for(int i=0;i<4;i++){
        double q[3];project(&best,pane[i],q);
        if(q[2]<best.t[2]*.38)return 0;
        out[2*i]=(float)(cx+f*q[0]/q[2]);out[2*i+1]=(float)(cy+f*q[1]/q[2]);
    }
    s->last=best;s->good=s->seen=now;s->valid=1;
    memcpy(s->corners,v,16*sizeof(float));memcpy(s->rect,out,8*sizeof(float));out[8]=1;
    return 2;
}

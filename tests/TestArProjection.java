package studio.luma.prism;

/** Runs on the desktop JDK without Android or ARCore. */
public final class TestArProjection {
    private static final float FX=1140, FY=1120, CX=608, CY=351;
    private static final float[] card=new float[8], panel=new float[8];

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }
    private static void near(float actual, double expected) {
        if (!(Math.abs(actual-expected)<.001))
            throw new AssertionError(actual+" expected "+expected);
    }
    private static float[] pose(double yaw, double roll) {
        float c=(float)Math.cos(yaw), s=(float)Math.sin(yaw);
        float a=(float)Math.cos(roll), b=(float)Math.sin(roll);
        return new float[]{a*c,b*c,-s,0, a*s,b*s,c,0, b,-a,0,0, .004f,-.007f,-.34f,1};
    }
    private static float project(float[] m) {
        return ArProjection.project(m,.054f,.086f,FX,FY,CX,CY,1280,720,card,panel);
    }
    private static void verify(float[] xy, int i, double yaw, double roll, double x, double y) {
        // Yaw around the vertical image axis, then roll about the optical axis.
        double z=.34+x*Math.sin(yaw);
        double side=x*Math.cos(yaw);
        double u=.004+side*Math.cos(roll)+y*Math.sin(roll);
        double v=.007-side*Math.sin(roll)+y*Math.cos(roll);
        near(xy[2*i],CX+FX*u/z);
        near(xy[2*i+1],CY+FY*v/z);
    }
    public static void main(String[] args) {
        int cases=0;
        for (int degrees=-65; degrees<=65; degrees+=5) {
            double yaw=Math.toRadians(degrees);
            for (int spin=0; spin<360; spin+=15) {
                double roll=Math.toRadians(spin);
                float q=project(pose(yaw,roll));
                check(q>.60f && q<=1, "valid image score");
                for (int i=0;i<4;i++) {
                    boolean left=i==0 || i==3, top=i<2;
                    verify(card,i,yaw,roll,left?-.027:.027,top?-.043:.043);
                    // Same physical units as card_tracker.cpp::fitPose.
                    double x=.027+.086*(-.012+((left?-24:220)+17)*.9/138);
                    double y=.086*(top?-74:74)*.9/138;
                    verify(panel,i,yaw,roll,x,y);
                }
                ++cases;
            }
        }
        check(project(pose(Math.PI,0))==0, "back facing");
        check(project(pose(Math.PI/2,0))==0, "edge on");
        float[] invalid=pose(0,0);
        invalid[14]=1;
        check(project(invalid)==0, "behind camera");
        invalid[14]=-5;
        check(project(invalid)==0, "too small");
        invalid[14]=Float.NaN;
        check(project(invalid)==0, "invalid pose");
        invalid=pose(0,0);
        invalid[12]=.25f;
        check(project(invalid)==0, "outside image");
        check(ArProjection.project(pose(0,0),0,.08f,FX,FY,CX,CY,1280,720,card,panel)==0,
                "unknown size");
        System.out.println("ArProjection: "+cases+" poses and 7 rejection cases passed.");
    }
}

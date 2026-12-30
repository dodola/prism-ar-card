package studio.luma.prism;

/**
 * One instance per analysis stream. Both observations must describe this exact
 * camera image, in unrotated image pixels. Only pass FULL_TRACKING images.
 * Prior measurements validate continuity, never supply output coordinates.
 */
final class HybridTracker {
    static final int NONE=0, VISION=1, SPATIAL=2, FUSED=3;
    private static final long MAX_GAP_NS=140_000_000L;
    private static final float SOLO_QUALITY=.65f;
    private final float[] priorCard=new float[8],priorPanel=new float[8];
    private final float[] blended=new float[17];
    private int source,priorFace;
    private long stamp;
    private boolean confirmed;

    int source(){return source;}

    int combine(long timeNs,int cvState,float[] v,int arFace,float[] cardXY,float[] panelXY,float confidence){
        source=cvState==0?NONE:VISION;
        // A replay may not count as a second independent observation.
        if(timeNs<=stamp)return cvState;
        boolean recent=timeNs-stamp<=MAX_GAP_NS;
        stamp=timeNs;
        int cvFace=cvState>>>4;
        boolean locked=(cvState&12)==8;
        // A partial tag pair still owns the tag slots, including during fade.
        // Never join different faces or promote a conflicting, fading target.
        if((cvState!=0 && (cvFace==0 || cvFace!=arFace)) ||
           arFace<1 || arFace>0x07ffffff || !(confidence>=.45f && confidence<=1) ||
           v==null || v.length<17 || !validPose(cardXY,0,panelXY)){
            priorFace=0;
            return cvState;
        }

        float size=span(cardXY,0);
        boolean strong=confidence>=SOLO_QUALITY;
        boolean continued=strong && recent && priorFace==arFace &&
                close(cardXY,0,priorCard,.65f*size) && close(panelXY,0,priorPanel,1.05f*size);
        boolean trustNext=continued;
        if(locked){
            boolean validCv=validPose(v,9,v);
            boolean sameCard=validCv && close(v,9,cardXY,.105f*size);
            if(sameCard && close(v,0,panelXY,.22f*size)){
                // One weight for every corner of the same physical plane.
                // Do not apply a second temporal filter on top of PoseTimeline.
                float w=.60f*confidence;
                for(int i=0;i<8;i++){
                    blended[i]=v[i]+w*(panelXY[i]-v[i]);
                    blended[9+i]=v[9+i]+w*(cardXY[i]-v[9+i]);
                }
                if(validPose(blended,9,blended)){
                    System.arraycopy(blended,0,v,0,8);
                    System.arraycopy(blended,9,v,9,8);
                    source=FUSED;
                    remember(strong?arFace:0,cardXY,panelXY,true);
                    return cvState;
                }
            }
            // On disagreement keep the optically measured pose. An exception
            // is an isolated jump of the CV card, or its extended far edge,
            // while a previously corroborated spatial pose remains steady.
            boolean stable=continued && confirmed && confidence>=.75f &&
                    close(cardXY,0,priorCard,.16f*size) && close(panelXY,0,priorPanel,.28f*size);
            boolean jumped=!validCv || !close(v,9,priorCard,.90f*size) ||
                    (sameCard && !close(v,0,priorPanel,.60f*size));
            if(!stable || !jumped){
                priorFace=0;
                return cvState;
            }
            // An apparently steady but stale AR position cannot veto a
            // moving optical target indefinitely. Require fresh agreement.
            trustNext=sameCard;
        }

        // A candidate without matching CV evidence needs two adjacent strong
        // observations. A missing or low-quality frame breaks this chain.
        remember(strong?arFace:0,cardXY,panelXY,trustNext);
        if(!continued)return cvState;
        System.arraycopy(panelXY,0,v,0,8);
        v[8]=1;
        System.arraycopy(cardXY,0,v,9,8);
        for(int i=17;i<v.length;i++)v[i]=0;
        source=SPATIAL;
        return (arFace<<4)|8;
    }

    private void remember(int face,float[] card,float[] panel,boolean trusted){
        priorFace=face;
        confirmed=trusted;
        System.arraycopy(card,0,priorCard,0,8);
        System.arraycopy(panel,0,priorPanel,0,8);
    }

    private static float distance2(float[] a,int i,float[] b,int j){
        float x=a[i]-b[j],y=a[i+1]-b[j+1];
        return x*x+y*y;
    }

    private static float span(float[] card,int start){
        float longest=0;
        for(int i=0;i<8;i+=2)
            longest=Math.max(longest,distance2(card,start+i,card,start+((i+2)&7)));
        return (float)Math.sqrt(longest);
    }

    private static boolean close(float[] a,int start,float[] b,float limit){
        for(int i=0;i<8;i+=2)if(distance2(a,start+i,b,i)>limit*limit)return false;
        return true;
    }

    private static boolean validPose(float[] card,int start,float[] panel){
        if(!convex(card,start) || !convex(panel,0))return false;
        // The native panel starts slightly inside the card's right edge.
        // This invariant also holds under sensor rotation and perspective.
        float size=span(card,start),near=.30f*size;
        return distance2(card,start+2,panel,0)<=near*near &&
               distance2(card,start+4,panel,6)<=near*near && span(panel,0)<7*size;
    }

    private static boolean convex(float[] p,int start){
        if(p==null || p.length<start+8)return false;
        for(int i=0;i<8;i+=2){
            int a=start+i,b=start+((i+2)&7),c=start+((i+4)&7);
            if(!(Math.abs(p[a])<=65536 && Math.abs(p[a+1])<=65536))return false;
            float cross=(p[b]-p[a])*(p[c+1]-p[a+1])-(p[b+1]-p[a+1])*(p[c]-p[a]);
            if(!(cross>=32))return false;
        }
        return true;
    }
}

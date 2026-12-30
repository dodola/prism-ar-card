package studio.luma.prism;

/** Require continuous pointing and a positive release before another activation. */
final class Dwell {
    private static final long AWAY=240;
    private long hold=650;
    void duration(int millis){hold=Math.max(300,Math.min(900,millis));reset();}
    private long began,previous=-1,left=-1;
    private int candidate=-1,fired=-1,samples;
    float progress;
    void reset(){
        candidate=fired=-1;previous=left=-1;samples=0;progress=0;
    }
    boolean offer(int key,long now){
        if(previous>=0 && now-previous>420){candidate=-1;progress=0;samples=0;}
        previous=now;
        if(key<0){
            progress=0;candidate=-1;samples=0;
            if(left<0)left=now;
            if(now-left>=AWAY)fired=-1;
            return false;
        }
        if(key==fired){left=-1;progress=1;return false;}
        if(fired>=0){
            if(left<0)left=now;
            if(now-left<AWAY){progress=0;return false;}
            fired=-1;
        }
        left=-1;
        if(key!=candidate){began=now;candidate=key;samples=0;}
        samples++;
        progress=Math.min(1f,(now-began)/(float)hold);
        if(samples>=3&&progress>=1){
            fired=key;candidate=-1;
            return true;
        }
        return false;
    }
}

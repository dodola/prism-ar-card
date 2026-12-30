package studio.luma.prism;

/** Keep exposure intervals, without assuming sensor and host clocks share an epoch.
 * A broken sensor clock must not prolong a lost pose or freeze motion prediction. */
final class FrameClock {
    private static final long MS=1_000_000L;
    private long sensor,receipt,time;
    // At very low input rates the previous measurement can already be expired
    // before the new image arrives. Give its own result a short chance to arrive
    // instead of alternating a blank preview and a projected one every frame.
    static boolean awaitMeasurement(long gap,long age,long wait){
        return gap>100*MS && age>70*MS && wait>=0 && wait<Math.min(60*MS,gap/3);
    }
    long tick(long capture,long now){
        long elapsed=Math.max(1,now-receipt);
        long step=capture-sensor;
        long next=time+step;
        if(time==0){
            next=Math.max(1,now);
        }else if(sensor<=0 || capture<=0 || step<MS || step>2000*MS ||
                 next<now-90*MS || next>now+90*MS){
            // Keep a monotonic clock even after duplicate, backwards, wildly
            // offset, incorrectly scaled or otherwise discontinuous timestamps.
            next=time+elapsed;
        }
        sensor=capture;receipt=now;time=next;
        return time;
    }
}

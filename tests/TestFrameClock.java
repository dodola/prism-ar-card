package studio.luma.prism;

public class TestFrameClock {
    static final long MS=1_000_000L;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);}
    public static void main(String[] args){
        FrameClock c=new FrameClock();
        long now=9_000*MS, raw=1_700_000_000_000_000_000L;
        long t=c.tick(raw,now);
        check(t==now,"map sensor epoch");
        check(c.tick(raw+33*MS,now+50*MS)==t+33*MS,"preserve exposure spacing");
        check(c.tick(raw+66*MS,now+67*MS)==t+66*MS,"preserve jittered spacing");
        for(long broken:new long[]{0,1,33000,MS*5,-MS,1000*MS,Long.MAX_VALUE}){
            c=new FrameClock();
            t=c.tick(raw,now);
            long older=t;
            for(int i=1;i<=20;i++){
                long actual=now+i*33*MS;
                long next=c.tick(raw+i*broken,actual);
                check(next>older&&Math.abs(next-actual)<=90*MS,"clock discontinuity "+broken);
                older=next;
            }
            check(older-t>500*MS,"stuck fade "+broken);
        }
        c=new FrameClock();
        t=c.tick(0,now);
        check(c.tick(0,now)>t,"duplicate clock");
        check(c.tick(0,now+900*MS)>t+800*MS,"missing frames");
        check(!FrameClock.awaitMeasurement(33*MS,180*MS,0),"never delay normal video");
        check(!FrameClock.awaitMeasurement(205*MS,0,0),"matching result is ready");
        check(FrameClock.awaitMeasurement(205*MS,205*MS,35*MS),"wait for sparse measurement");
        check(!FrameClock.awaitMeasurement(205*MS,205*MS,60*MS),"bound sparse wait");
        System.out.println("PASS sparse preview, camera clock epochs, jitter, gaps and seven sensor failure patterns");
    }
}

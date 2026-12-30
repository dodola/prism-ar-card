package studio.luma.prism;
public class TestDwell4 {
    public static void main(String[] args){
        for(int delay:new int[]{300,450,650,900}) {
            Dwell d=new Dwell(); d.duration(delay);
            int n=0;
            for(int t=0;t<=3000;t+=25)if(d.offer(1,t)){
                if(t!=delay)throw new AssertionError("timing "+delay+" got "+t);
                n++;
            }
            if(n!=1)throw new AssertionError("latch");
            d.offer(-1,3025);d.offer(-1,3325);
            for(int t=3350;t<5000;t+=25)if(d.offer(1,t))n++;
            if(n!=2)throw new AssertionError("rearm");
            for(int t=5000;t<7000;t+=25)if(d.offer(2,t)){
                if(t<5250+delay)throw new AssertionError("switch guard");
                n++;
            }
            if(n!=3)throw new AssertionError("switch");
            d.reset();
            for(int t=0;t<=5000;t+=15)if(d.offer(t/210%2,t))throw new AssertionError("pass-by");
            d.reset();
            if(d.offer(1,0)||d.offer(1,350)||d.offer(1,920)||d.offer(1,1200))throw new AssertionError("missed frames");
            System.out.println("OK "+delay+"ms timing, continuous hold, re-arm, target switch, pass-by, stale");
        }
    }
}

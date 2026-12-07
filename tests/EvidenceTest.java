import elite.Evidence;
import java.util.*;
public class EvidenceTest {
 static int count;
 static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);System.out.println("PASS: "+name);count++;}
 static boolean run(Evidence e,int n,double dx,double dy,boolean ground,boolean exempt,Evidence.Kind kind){boolean found=false;for(int i=0;i<n;i++)for(var f:e.motion(dx,dy,0,ground,exempt,9,6))if(f.kind()==kind)found=true;return found;}
 public static void main(String[] args){
  check(!run(new Evidence(),100,.28,0,true,false,Evidence.Kind.SPEED),"normal ground movement");
  check(run(new Evidence(),60,.8,0,true,false,Evidence.Kind.SPEED),"sustained excessive movement");
  check(!run(new Evidence(),3,3,0,true,false,Evidence.Kind.SPEED),"short movement burst");
  check(!run(new Evidence(),100,.8,0,true,true,Evidence.Kind.SPEED),"exempt movement");
  check(run(new Evidence(),60,0,.22,false,false,Evidence.Kind.FLIGHT_ASCEND),"sustained ascent");
  check(!run(new Evidence(),160,0,0,false,false,Evidence.Kind.FLIGHT_HOVER),"unchanged unsupported position is ambiguous; no hover alert");
  check(run(new Evidence(),80,.12,0,false,false,Evidence.Kind.FLIGHT_HOVER),"sustained active horizontal hover");
  check(!run(new Evidence(),29,.12,0,false,false,Evidence.Kind.FLIGHT_HOVER),"29-tick hover does not alert");
  Evidence freeze=new Evidence();run(freeze,20,.12,0,false,false,Evidence.Kind.FLIGHT_HOVER);check(!run(freeze,100,0,0,false,false,Evidence.Kind.FLIGHT_HOVER),"movement followed by frozen samples does not alert");
  Evidence spike=new Evidence();boolean spikeFlag=false;for(int i=0;i<100;i++)spikeFlag|=!spike.motion(i==30?16:.28,0,0,true,false,10.5,6).isEmpty();check(!spikeFlag,"one large speed spike does not alert");
  check(!run(new Evidence(),200,.44,0,true,false,Evidence.Kind.SPEED),"sustained 8.8 blocks/sec under conservative floor");
  Evidence decay=new Evidence();run(decay,100,.8,0,true,false,Evidence.Kind.SPEED);run(decay,250,.2,0,true,false,Evidence.Kind.SPEED);check(decay.score(Evidence.Kind.SPEED)==0,"clean play decays speed suspicion");
  check(!run(new Evidence(),100,0,0,true,false,Evidence.Kind.FLIGHT_HOVER),"stationary on ground");
  check(!run(new Evidence(),100,0,-.5,false,false,Evidence.Kind.FLIGHT_HOVER),"ordinary falling");
  check(!run(new Evidence(),100,0,.22,false,true,Evidence.Kind.FLIGHT_ASCEND),"exempt ascent");
  Evidence jump=new Evidence();boolean flagged=false;for(int j=0;j<10;j++){for(double y:new double[]{.42,.34,.25,.17,.08,0,-.08,-.16,-.24,-.32})flagged|=!jump.motion(.28,y,0,false,false,9,6).isEmpty();flagged|=!jump.motion(.28,0,0,true,false,9,6).isEmpty();}check(!flagged,"repeated normal jumps");
  Evidence a=new Evidence(),b=new Evidence();run(a,60,.8,0,true,false,Evidence.Kind.SPEED);check(b.score(Evidence.Kind.SPEED)==0,"independent players");a.resetMotion();check(a.score(Evidence.Kind.SPEED)==0,"motion reset");
  Evidence c=new Evidence();boolean timed=false;for(int i=0;i<30;i++)timed|=!c.attack(12L*i,6).isEmpty();check(timed,"regular combat timing heuristic");
  Evidence d=new Evidence();long t=0;boolean irregular=false;for(int i=0;i<40;i++){t+=new int[]{7,11,19,9,16}[i%5];irregular|=!d.attack(t,6).isEmpty();}check(!irregular,"irregular combat timing");
  c.resetCombat();check(c.score(Evidence.Kind.COMBAT_TIMING)==0,"combat reset");
  Evidence expanded=new Evidence();
  for(int i=0;i<120;i++)expanded.motion(.8,0,0,true,false,10.5,20);
  check(expanded.score(Evidence.Kind.SPEED)>30 && expanded.score(Evidence.Kind.SPEED)<100,"scores accumulate beyond old cap without rescaling increments");
  for(int i=0;i<400;i++)expanded.motion(.8,0,0,true,false,10.5,20);
  check(expanded.score(Evidence.Kind.SPEED)==100,"speed caps at 100");
  for(int i=0;i<800;i++)expanded.motion(.2,0,0,true,false,10.5,20);
  check(expanded.score(Evidence.Kind.SPEED)==0,"clean evaluations still decay to zero");
  System.out.println(count+" checks passed");
 }
}

import elite.*;
import java.util.*;
public class KillAuraTest {
    static int count;
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);System.out.println("PASS: "+msg);count++;}
    static final UUID A=UUID.randomUUID(), B=UUID.randomUUID();
    static List<Evidence.Finding> hit(Evidence e,long tick,long ms,UUID target){return e.killAura(tick,ms*1_000_000L,target,6);}
    public static void main(String[] args){
        Evidence e=new Evidence();boolean timing=false;
        for(int i=0;i<6;i++) timing|=!hit(e,i*10,i*500,A).isEmpty();
        check(!timing&&e.score(Evidence.Kind.KILLAURA)==4,"first regular sequence adds four points but stays below test alert threshold");
        for(int i=6;i<10;i++)timing|=hit(e,i*10,i*500,A).stream().anyMatch(f->f.kind()==Evidence.Kind.KILLAURA);
        check(timing&&e.score(Evidence.Kind.KILLAURA)==8,"repeated regular timing raises a KillAura finding");
        check(e.score(Evidence.Kind.KILLAURA_TARGET)==0,"single target does not score switching");
        e=new Evidence();long ms=0;boolean irregular=false;
        for(int i=0;i<40;i++){ms+=new int[]{300,700,450,950,550}[i%5];irregular|=!hit(e,i*20,ms,A).isEmpty();}
        check(!irregular,"irregular single-target attacks do not alert");
        e=new Evidence();boolean switching=false;
        for(int i=0;i<9;i++) switching|=hit(e,i*4,i*200,i%2==0?A:B).stream().anyMatch(f->f.kind()==Evidence.Kind.KILLAURA_TARGET);
        check(switching&&e.score(Evidence.Kind.KILLAURA_TARGET)==8,"repeated rapid target switches raise a finding");
        e=new Evidence();for(int i=0;i<10;i++)hit(e,i*20,i*1000,i%2==0?A:B);
        check(e.score(Evidence.Kind.KILLAURA_TARGET)==0,"slow switching outside rolling window does not score");
        e=new Evidence();for(int i=0;i<20;i++)hit(e,10,i*10,i%2==0?A:B);
        check(e.score(Evidence.Kind.KILLAURA_TARGET)==0&&e.score(Evidence.Kind.KILLAURA)==0,"same-tick hits cannot inflate scores");
        e=new Evidence();for(int i=0;i<12;i++)hit(e,i*4,i*200,i%2==0?A:B);
        hit(e,100,6000,A);check(e.score(Evidence.Kind.KILLAURA)==0&&e.score(Evidence.Kind.KILLAURA_TARGET)==0,"inactivity resets KillAura history and points");
        for(int i=1;i<15;i++)hit(e,100+i*4,6000+i*200,i%2==0?A:B);
        e.resetCombat();check(e.score(Evidence.Kind.KILLAURA)==0&&e.score(Evidence.Kind.KILLAURA_TARGET)==0,"combat lifecycle reset clears both checks");
        e=new Evidence();for(int i=0;i<120;i++)hit(e,i*4,i*200,i%2==0?A:B);
        check(e.score(Evidence.Kind.KILLAURA)==100&&e.score(Evidence.Kind.KILLAURA_TARGET)==100,"independent combat scores cap at 100");
        check(new Evidence().score(Evidence.Kind.KILLAURA)==0,"another player has independent evidence");
        var board=new SuspicionBoard();boolean listed=false;
        for(int i=0;i<100;i++){listed|=board.observe(A,"A",new Evidence.Finding(Evidence.Kind.KILLAURA,30,4),i,24,100);listed|=board.observe(A,"A",new Evidence.Finding(Evidence.Kind.KILLAURA_TARGET,30,4),i,24,100);}
        check(!listed&&board.ranked(99).isEmpty(),"combat-only scores never populate movement suspicion list");
        System.out.println(count+" KillAura engine checks passed");
    }
}

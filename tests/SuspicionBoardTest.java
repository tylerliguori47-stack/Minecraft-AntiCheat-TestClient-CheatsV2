import elite.*;
import java.util.*;
public class SuspicionBoardTest {
 static int count;
 static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);System.out.println("PASS: "+name);count++;}
 static Evidence.Finding speed(double score){return new Evidence.Finding(Evidence.Kind.SPEED,score,15);}
 static boolean feed(SuspicionBoard b, UUID id, String name, Evidence.Finding f,long start,long end){boolean result=false;for(long t=start;t<=end;t+=5)result|=b.observe(id,name,f,t,80,100);return result;}
 public static void main(String[] args){
   var b=new SuspicionBoard(); var a=UUID.randomUUID();var c=UUID.randomUUID();
   check(!feed(b,a,"Alpha",speed(79.9),0,100),"below threshold ignored");
   check(!feed(b,a,"Alpha",new Evidence.Finding(Evidence.Kind.COMBAT_TIMING,100,0),0,100),"combat timing excluded");
   check(!b.observe(a,"Alpha",speed(100),110,80,100),"isolated maximum score cannot list player");
   check(!feed(b,a,"Alpha",speed(86),115,145),"less than 40 ticks is insufficient");
   check(b.observe(a,"Alpha",speed(86),150,80,100),"40 ticks sustained high evidence creates listing");
   check(!b.observe(a,"Alpha",speed(100),155,80,100),"repeat high evidence does not announce");
   check(b.ranked(155).get(0).peak()==100,"peak increases");
   check(!feed(b,c,"Beta",speed(86),160,175),"second player evidence independent");
   b.interrupt(c);
   check(!feed(b,c,"Beta",speed(86),180,215),"grace resets pending confirmation");
   check(b.observe(c,"Beta",speed(86),220,80,100),"fresh continuous evidence confirms after grace");
   check(b.ranked(220).get(0).id().equals(a),"descending ranking");
   check(b.ranked(254).size()==2,"active listings retained until expiry");
   check(b.ranked(255).size()==1,"expires at configured lifetime");
   check(b.dismiss("BETA",256).orElseThrow().equals(c)&&b.ranked(256).isEmpty(),"moderator dismissal");
   check(!feed(b,c,"Beta",speed(100),260,295),"dismissal resets pending confirmation");
   check(b.observe(c,"Beta",speed(100),300,80,100),"new sustained evidence may relist");
   b.clear();check(b.ranked(300).isEmpty(),"session reset");
   check(!feed(b,a,"Alpha",speed(100),310,330)&&!feed(b,a,"Alpha",speed(100),350,370),"gaps break confirmation");
   var hover=new Evidence.Finding(Evidence.Kind.FLIGHT_HOVER,100,40);
   check(!feed(b,a,"Alpha",hover,375,400),"different check cannot borrow speed confirmation");
   b.clear();boolean listed=false;var e=new Evidence();for(int t=0;t<180;t++)for(var f:e.motion(0,0,0,false,false,10.5,20))listed|=b.observe(c,"Beta",f,t,80,100);check(!listed&&b.ranked(180).isEmpty(),"stationary false-positive replay never enters suspicion");
   e=new Evidence();for(int t=0;t<180;t++)for(var f:e.motion(0,.22,0,false,false,10.5,20))listed|=b.observe(a,"Alpha",f,t,80,100);check(listed,"sustained simulated ascent enters suspicion");
   System.out.println(count+" suspicion checks passed");
 }
}

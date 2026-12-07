import elite.*;
import java.lang.reflect.*;
import java.util.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerKickEvent;

/** Offline adapter checks using compile-signature stand-ins, not a Paper server. */
public class AdapterTest {
 static int count;
 static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);System.out.println("PASS: "+msg);count++;}
 static class Sender implements CommandSender {
   final Set<String> permissions;final List<String> messages=new ArrayList<>();
   Sender(String... p){permissions=Set.of(p);}
   public String getName(){return "TestSender";}
   public boolean hasPermission(String p){return permissions.contains(p);}
   public void sendMessage(String s){messages.add(s);}
   String output(){return String.join("\n",messages);}
 }
 static Command cmd(String name){return new Command(){public String getName(){return name;}};}
 static void run(ElitePlugin plugin,Sender s,String cmd,String... args){s.messages.clear();if(!plugin.onCommand(s,cmd(cmd),cmd,args))throw new AssertionError("unexpected command failure");}
 static void set(ElitePlugin p,String name,boolean value)throws Exception {Field f=ElitePlugin.class.getDeclaredField(name);f.setAccessible(true);f.setBoolean(p,value);}
 static class Kick extends PlayerKickEvent {
   final boolean cancelled,banned; final Cause cause;String leave;
   Kick(boolean cancelled,boolean banned,Cause cause){this.cancelled=cancelled;this.banned=banned;this.cause=cause;}
   public boolean isCancelled(){return cancelled;}
   public Cause getCause(){return cause;}
   public void setLeaveMessage(String s){leave=s;}
   public Player getPlayer(){return (Player)Proxy.newProxyInstance(Player.class.getClassLoader(),new Class[]{Player.class},(p,m,a)->switch(m.getName()){case "getName"->"TestPlayer";case "isBanned"->banned;default->throw new AssertionError(m.getName());});}
 }
 public static void main(String[] args)throws Exception {
   ElitePlugin p=new ElitePlugin();set(p,"suspicionEnabled",true);set(p,"removalNotices",true);
   Sender normal=new Sender(),staff=new Sender("acelite.suspicion"),admin=new Sender("acelite.admin");
   run(p,normal,"achelp");check(normal.output().contains("Suspicion is not proof")&&!normal.output().contains("/acelite dismiss")&&!normal.output().contains("/suspicionlist"),"public help explains without exposing staff commands");
   run(p,normal,"suspicionlist");check(normal.output().contains("staff-only")&&!normal.output().contains("points"),"ordinary player cannot view suspicion list");
   run(p,staff,"suspicionlist");check(staff.output().contains("ELITE SUSPICION LIST"),"authorized viewer can view list");
   run(p,admin,"suspicionlist");check(admin.output().contains("ELITE SUSPICION LIST"),"administrator can view list");
   run(p,normal,"acelite","status");check(normal.output().contains("do not have permission"),"status access restricted");
   run(p,normal,"acelite","reload");check(normal.output().contains("do not have permission"),"reload access restricted");
   run(p,admin,"acelite","status");check(admin.output().contains("0.6.7"),"admin status shows version");
   run(p,admin,"achelp");check(admin.output().contains("/acelite clear <player>")&&admin.output().contains("/suspicionlist"),"staff help contains tools");
   Field threshold=ElitePlugin.class.getDeclaredField("threshold");threshold.setAccessible(true);threshold.setDouble(p,20);
   Field suspicionThreshold=ElitePlugin.class.getDeclaredField("suspicionThreshold");suspicionThreshold.setAccessible(true);suspicionThreshold.setDouble(p,80);
   run(p,normal,"acscore");check(normal.output().contains("do not have permission")&&!normal.output().contains("CRITICAL"),"ordinary player cannot access scoring guide");
   run(p,admin,"acscore");check(admin.output().contains("100/100: CRITICAL")&&admin.output().contains("Not conclusive proof"),"maximum score described as urgent review not proof");
   check(admin.output().contains("per player AND per check")&&admin.output().contains("not percentages"),"guide explains separate scores");
   check(admin.output().contains("adds 2")&&admin.output().contains("subtract 0.75"),"guide describes actual scoring increments and decay");
   check(admin.output().contains("80.00")&&admin.output().contains("40 ticks")&&admin.output().contains("recent peak"),"guide describes list confirmation and peak semantics");
   suspicionThreshold.setDouble(p,90);run(p,admin,"acscore");check(admin.output().contains("90.00"),"guide uses configured threshold");suspicionThreshold.setDouble(p,80);
   run(p,normal,"achelp");check(!normal.output().contains("/acscore"),"public help does not advertise private scoring guide");
   run(p,admin,"achelp");check(admin.output().contains("/acscore"),"operator help advertises scoring guide");
   Field boardField=ElitePlugin.class.getDeclaredField("suspicions");boardField.setAccessible(true);SuspicionBoard board=(SuspicionBoard)boardField.get(p);
   UUID id=UUID.randomUUID();for(long t=-40;t<=0;t+=5)board.observe(id,"TestPlayer",new Evidence.Finding(Evidence.Kind.SPEED,100,15),t,80,100);
   run(p,admin,"suspicionlist");check(admin.output().contains("100.0/100")&&admin.output().contains("CRITICAL")&&admin.output().contains("not confirmed cheating"),"maximum peak labeled critical on private list");
   UUID second=UUID.randomUUID(),pending=UUID.randomUUID();
   for(long t=-40;t<=0;t+=5)board.observe(second,"Second",new Evidence.Finding(Evidence.Kind.SPEED,100,15),t,80,100);
   for(long t=-35;t<=0;t+=5)board.observe(pending,"Pending",new Evidence.Finding(Evidence.Kind.SPEED,100,15),t,80,100);
   run(p,normal,"suspicionlist","clear");check(normal.output().contains("do not have permission")&&board.ranked(0).size()==2,"ordinary player cannot clear board");
   run(p,staff,"suspicionlist","clear");check(staff.output().contains("do not have permission")&&board.ranked(0).size()==2,"list-only staff cannot clear board");
   var player=(Player)Proxy.newProxyInstance(Player.class.getClassLoader(),new Class[]{Player.class},(obj,m,a)->switch(m.getName()){case "getUniqueId"->id;default->throw new AssertionError(m.getName());});
   var stateMethod=ElitePlugin.class.getDeclaredMethod("state",Player.class);stateMethod.setAccessible(true);Object state=stateMethod.invoke(p,player);
   var evidenceField=state.getClass().getDeclaredField("evidence");evidenceField.setAccessible(true);Evidence evidence=(Evidence)evidenceField.get(state);
   for(int t=0;t<100;t++)evidence.motion(1,0,0,true,false,10.5,6);
   for(int t=0;t<16;t++)evidence.killAura(t*10,1_000_000_000L+t*500_000_000L,second,6);
   double combatScore=evidence.score(Evidence.Kind.KILLAURA);
   check(evidence.score(Evidence.Kind.SPEED)>0&&combatScore>0,"test has active motion and combat evidence");
   var logFile=java.nio.file.Files.createTempFile("elite-clear-test", ".log");
   java.nio.file.Files.writeString(logFile,"historical violation\n");
   var logField=ElitePlugin.class.getDeclaredField("log");logField.setAccessible(true);logField.set(p,logFile);
   run(p,admin,"suspicionlist","clear");check(admin.output().contains("2 entries removed")&&board.ranked(0).isEmpty(),"admin clears all confirmed entries");
   check(evidence.score(Evidence.Kind.SPEED)==0&&evidence.score(Evidence.Kind.KILLAURA)==combatScore,"clear resets movement but preserves combat evidence");
   check(!board.observe(pending,"Pending",new Evidence.Finding(Evidence.Kind.SPEED,100,15),5,80,100),"clear discards pending confirmation");
   check(java.nio.file.Files.readString(logFile).equals("historical violation\n"),"clear preserves historical violation log");
   java.nio.file.Files.delete(logFile);
   run(p,admin,"suspicionlist");check(admin.output().contains("No recent high-suspicion players"),"list reports empty after clear");
   for(long t=10;t<=50;t+=5)board.observe(pending,"Pending",new Evidence.Finding(Evidence.Kind.SPEED,100,15),t,80,100);
   check(board.ranked(50).size()==1,"new sustained evidence can relist after clear");
   run(p,admin,"suspicionlist","clear");check(board.ranked(50).isEmpty()&&admin.output().contains("1 entries removed"),"admin clear works");
   run(p,admin,"suspicionlist","clear");check(admin.output().contains("0 entries removed"),"clearing empty list is safe");
   run(p,admin,"achelp");check(admin.output().contains("/acelite clear"),"admin help advertises clear command");
   run(p,admin,"acscore");check(admin.output().contains("/suspicionlist clear"),"scoring guide advertises clear command");
   Kick k=new Kick(false,false,PlayerKickEvent.Cause.KICK_COMMAND);p.removal(k);check(k.leave.contains("was kicked")&&!k.leave.contains("cheat"),"actual kick message does not accuse cheating");
   k=new Kick(false,true,PlayerKickEvent.Cause.KICK_COMMAND);p.removal(k);check(k.leave.contains("was banned"),"ban status classified correctly");
   k=new Kick(false,false,PlayerKickEvent.Cause.BANNED);p.removal(k);check(k.leave.contains("was banned"),"Paper banned cause classified correctly");
   k=new Kick(true,false,PlayerKickEvent.Cause.KICK_COMMAND);p.removal(k);check(k.leave==null,"cancelled kick not announced");
   set(p,"removalNotices",false);k=new Kick(false,false,PlayerKickEvent.Cause.KICK_COMMAND);p.removal(k);check(k.leave==null,"disabled removal notices leave message unchanged");
   var registered=new ArrayList<org.bukkit.event.Listener>();
   org.bukkit.plugin.java.JavaPlugin.testServer=new org.bukkit.Server(){
      public double[] getTPS(){return new double[]{20};}
      public org.bukkit.plugin.PluginManager getPluginManager(){return (listener,plugin)->registered.add(listener);}
      public org.bukkit.scheduler.BukkitScheduler getScheduler(){return (plugin,task,delay,period)->null;}
   };
   var startup=new ElitePlugin();startup.onEnable();
   check(registered.size()==2&&registered.get(0)==startup&&registered.get(1) instanceof KillAuraCheck,"onEnable registers original and KillAura listeners exactly once");
   var handler=KillAuraCheck.class.getMethod("onAttack",org.bukkit.event.entity.EntityDamageByEntityEvent.class).getAnnotation(org.bukkit.event.EventHandler.class);
   check(handler.ignoreCancelled()&&handler.priority()==org.bukkit.event.EventPriority.MONITOR,"KillAura listener observes only non-cancelled events at MONITOR");
   run(startup,admin,"acelite","status");check(admin.output().contains("killaura=true"),"KillAura enabled by default and visible in status");
   run(startup,admin,"acscore");check(admin.output().contains("KillAura")&&admin.output().contains("Combat heuristics cannot add a player to the list"),"operator guide explains KillAura scoring and limitations");
   run(startup,normal,"acscreen","TestPlayer");check(normal.output().contains("do not have permission"),"screen is private to admin");
   run(startup,staff,"acscreen","TestPlayer");check(staff.output().contains("do not have permission"),"view-only staff cannot inspect");
   run(startup,admin,"acscreen","Missing");check(admin.output().contains("not online")&&admin.output().contains("elite-violations.log"),"offline player is not presented as clean");
   UUID screenId=UUID.randomUUID();int[] ping={45};
   Player screenPlayer=(Player)Proxy.newProxyInstance(Player.class.getClassLoader(),new Class[]{Player.class},(obj,m,a)->switch(m.getName()){
       case "getUniqueId"->screenId;case "getName"->"ScreenPlayer";case "getPing"->ping[0];case "getGameMode"->org.bukkit.GameMode.SURVIVAL;case "isDead"->false;default->throw new AssertionError(m.getName());});
   org.bukkit.Bukkit.online=List.of(screenPlayer);
   set(startup,"healthy",true);
   run(startup,admin,"acscreen","screenplayer");check(admin.output().contains("not yet sampled")&&admin.output().contains("Overall suspicion: unavailable"),"case-insensitive online lookup; missing state stays unavailable");
   var screenState=stateMethod.invoke(startup,screenPlayer);
   var screenEvidence=(Evidence)evidenceField.get(screenState);
   var graceField=screenState.getClass().getDeclaredField("grace");graceField.setAccessible(true);graceField.setLong(screenState,0);
   run(startup,admin,"acscreen","ScreenPlayer");check(admin.output().contains("Overall suspicion: 0.0/100")&&admin.output().contains("NO CURRENT BASIS FOR A BAN")&&admin.output().contains("KillAura target switching"),"clean report shows all six checks and no current ban basis");
   var screenLog=java.nio.file.Files.createTempFile("elite-screen-test", ".log");logField.set(startup,screenLog);
   var reportMethod=ElitePlugin.class.getDeclaredMethod("report",Player.class,screenState.getClass(),Evidence.Finding.class);reportMethod.setAccessible(true);
   var tickField=ElitePlugin.class.getDeclaredField("tick");tickField.setAccessible(true);
   for(int t=1;t<=340;t++){tickField.setLong(startup,t);for(var f:screenEvidence.motion(1,0,0,true,false,10.5,6))reportMethod.invoke(startup,screenPlayer,screenState,f);}
   check(screenEvidence.score(Evidence.Kind.SPEED)==100,"screen test reaches critical movement score");
   run(startup,admin,"acscreen","ScreenPlayer");String reviewed=admin.output();check(reviewed.contains("PRIORITY STAFF REVIEW")&&reviewed.contains("LISTED")&&reviewed.contains("Ban reasoning")&&reviewed.contains("independent corroboration"),"sustained critical finding reports priority review with reasons and no automatic ban");
   check(reviewed.contains("Findings:")&&reviewed.contains("Peak: 100.0/100")&&reviewed.contains("blocks per 20 ticks")&&reviewed.contains("ping 45"),"inspection includes peak, count, measured value and detection context");
   check(screenEvidence.score(Evidence.Kind.SPEED)==100,"inspection leaves current score intact");
   ping[0]=250;run(startup,admin,"acscreen","ScreenPlayer");check(admin.output().contains("Recommendation: HOLD")&&!admin.output().contains("PRIORITY STAFF REVIEW"),"high latency prevents priority ban review");ping[0]=45;
   run(startup,admin,"suspicionlist","clear");run(startup,admin,"acscreen","ScreenPlayer");check(admin.output().contains("not listed")&&admin.output().contains("Overall suspicion: 0.0/100")&&!admin.output().contains("Peak: 100.0/100"),"clear resets movement review history as well as scores and list");
   check(java.nio.file.Files.size(screenLog)>0,"inspection and clear preserve persistent evidence");
   for(int t=1;t<=115;t++)for(var f:screenEvidence.killAura(340+t*10,1_000_000_000L+t*500_000_000L,UUID.nameUUIDFromBytes(new byte[]{1}),6))reportMethod.invoke(startup,screenPlayer,screenState,f);
   run(startup,admin,"acscreen","ScreenPlayer");check(admin.output().contains("Overall suspicion: 100.0/100")&&admin.output().contains("MONITOR / REVIEW")&&admin.output().contains("heuristic only")&&!admin.output().contains("PRIORITY STAFF REVIEW"),"critical combat-only score does not recommend a ban");
   UUID otherId=UUID.randomUUID();
   Player other=(Player)Proxy.newProxyInstance(Player.class.getClassLoader(),new Class[]{Player.class},(obj,m,a)->switch(m.getName()){case "getUniqueId"->otherId;case "getName"->"OtherPlayer";default->throw new AssertionError(m.getName());});
   org.bukkit.Bukkit.online=List.of(screenPlayer,other);
   Object otherState=stateMethod.invoke(startup,other); Evidence otherEvidence=(Evidence)evidenceField.get(otherState);
   for(int i=0;i<100;i++)otherEvidence.motion(1,0,0,true,false,10.5,20);
   double otherBefore=otherEvidence.score(Evidence.Kind.SPEED);
   run(startup,normal,"acelite","clear","ScreenPlayer");check(normal.output().contains("do not have permission")&&screenEvidence.score(Evidence.Kind.KILLAURA)==100,"regular player cannot reset an individual");
   run(startup,staff,"acelite","clear","ScreenPlayer");check(staff.output().contains("do not have permission"),"view-only staff cannot reset an individual");
   String saved=java.nio.file.Files.readString(screenLog);
   run(startup,admin,"acelite","clear","screenplayer");check(admin.output().contains("all six scores")&&screenEvidence.score(Evidence.Kind.KILLAURA)==0,"individual clear works for unlisted online player, case insensitive");
   run(startup,admin,"acscreen","ScreenPlayer");check(admin.output().contains("Overall suspicion: 0.0/100")&&!admin.output().contains("Peak: 100.0/100"),"individual clear removes active scores and session history");
   check(otherEvidence.score(Evidence.Kind.SPEED)==otherBefore&&otherBefore>0,"individual reset preserves other player evidence");
   check(java.nio.file.Files.readString(screenLog).equals(saved),"individual reset preserves historical evidence log");
   run(startup,admin,"acelite","clear","Missing");check(admin.output().contains("No online player or active suspicion entry"),"unknown player is reported without side effects");
   SuspicionBoard activeBoard=(SuspicionBoard)boardField.get(startup);
   long current=tickField.getLong(startup);
   for(long t=current-40;t<=current;t+=5) {
      activeBoard.observe(screenId,"ScreenPlayer",new Evidence.Finding(Evidence.Kind.SPEED,100,15),t,80,100);
      activeBoard.observe(otherId,"OtherPlayer",new Evidence.Finding(Evidence.Kind.SPEED,100,15),t,80,100);
   }
   check(activeBoard.ranked(current).size()==2,"two independent confirmed entries ready for reset");
   run(startup,admin,"acelite","clear","ScreenPlayer");check(activeBoard.ranked(current).size()==1&&activeBoard.ranked(current).get(0).id().equals(otherId),"individual clear removes only target's confirmed entry");
   check(!activeBoard.observe(screenId,"ScreenPlayer",new Evidence.Finding(Evidence.Kind.SPEED,100,15),current+5,80,100),"individual clear removes pending confirmation");
   org.bukkit.Bukkit.online=List.of(screenPlayer);
   run(startup,admin,"acelite","clear","OtherPlayer");check(activeBoard.ranked(current).isEmpty(),"offline listed player can be cleared");
   ElitePlugin legacy=new ElitePlugin(); legacy.getConfig().set("alert-score",6.0); legacy.getConfig().set("suspicion.threshold",24.0);
   var migrate=ElitePlugin.class.getDeclaredMethod("migrateSettings");migrate.setAccessible(true);migrate.invoke(legacy);
   check(legacy.getConfig().getDouble("alert-score",0)==20&&legacy.getConfig().getDouble("suspicion.threshold",0)==80&&legacy.getConfig().getInt("score-scale",0)==100,"legacy config thresholds migrate to 100 scale");
   migrate.invoke(legacy);check(legacy.getConfig().getDouble("alert-score",0)==20&&legacy.getConfig().getDouble("suspicion.threshold",0)==80,"migration is idempotent");
   legacy.getConfig().set("alert-score",10.0);migrate.invoke(legacy);check(legacy.getConfig().getDouble("alert-score",0)==10,"custom new-scale threshold preserved");
   java.nio.file.Files.delete(screenLog);org.bukkit.Bukkit.online=List.of();
   run(startup,admin,"achelp");check(admin.output().contains("/acscreen <player>"),"staff help advertises screen");
   run(startup,normal,"achelp");check(!normal.output().contains("/acscreen"),"public help keeps screen private");
   org.bukkit.Bukkit.online=List.of(screenPlayer);
   run(startup,normal,"acnote","ScreenPlayer","test");check(normal.output().contains("do not have permission"),"regular player cannot write notes");
   run(startup,staff,"acnotes","ScreenPlayer");check(staff.output().contains("do not have permission"),"view-only staff cannot read notes");
   run(startup,admin,"acnote","screenplayer","Reviewed","movement");check(admin.output().contains("Staff note saved"),"admin adds multi-word note case-insensitively");
   run(startup,admin,"acnotes","ScreenPlayer");check(admin.output().contains("TestSender | ScreenPlayer | Reviewed movement"),"read note with staff author and player");
   run(startup,admin,"acscreen","ScreenPlayer");check(admin.output().contains("Reviewed movement"),"screen includes note");
   run(startup,admin,"acelite","clear","ScreenPlayer");run(startup,admin,"acnotes","ScreenPlayer");check(admin.output().contains("Reviewed movement"),"individual reset preserves notes");
   run(startup,admin,"suspicionlist","clear");run(startup,admin,"acnotes","ScreenPlayer");check(admin.output().contains("Reviewed movement"),"global reset preserves notes");
   org.bukkit.Bukkit.online=List.of();org.bukkit.Bukkit.offline=new org.bukkit.OfflinePlayer[]{new org.bukkit.OfflinePlayer(){public UUID getUniqueId(){return screenId;}public String getName(){return "ScreenPlayer";}}};
   ElitePlugin restarted=new ElitePlugin();run(restarted,admin,"acnotes","ScreenPlayer");check(admin.output().contains("Reviewed movement"),"notes persist across plugin instances and offline lookup");
   run(restarted,admin,"acnote","ScreenPlayer","Offline observation");run(restarted,admin,"acnotes","ScreenPlayer");check(admin.output().indexOf("Offline observation")<admin.output().indexOf("Reviewed movement"),"offline note and newest-first history");
   run(restarted,admin,"acnote","Missing","test");check(admin.output().contains("Unknown player"),"unknown player rejected");
   run(restarted,admin,"acnote","ScreenPlayer","x".repeat(301));check(admin.output().contains("1-300"),"oversized note rejected");
   run(restarted,admin,"acnote","ScreenPlayer","bad\nline");check(admin.output().contains("1-300"),"multiline note rejected");
   run(restarted,admin,"achelp");check(admin.output().contains("/acnote <player> <note>")&&admin.output().contains("/acnotes <player>")&&!admin.output().contains("acinspect")&&!admin.output().contains("suslist"),"help lists canonical commands only");
   for(String sub:List.of("help","score","scoring","clear"))check(!restarted.onCommand(admin,cmd("acelite"),"acelite",new String[]{sub}),"removed subcommand: "+sub);
   for(String sub:List.of("inspect","screen","reset","dismiss"))check(!restarted.onCommand(admin,cmd("acelite"),"acelite",new String[]{sub,"ScreenPlayer"}),"removed subcommand: "+sub);
   check(!restarted.onCommand(admin,cmd("suspicionlist"),"suspicionlist",new String[]{"clear","ScreenPlayer"}),"removed duplicate individual reset");
   for(String alias:List.of("acinspect","suspicelist","suslist"))check(!restarted.onCommand(admin,cmd(alias),alias,new String[0]),"removed command alias: "+alias);
   java.nio.file.Files.deleteIfExists(restarted.getDataFolder().toPath().resolve("staff-notes").resolve(screenId+".txt"));
   System.out.println(count+" offline adapter checks passed");
 }
}

package elite;

import java.util.*;
import java.util.logging.Level;
import java.nio.file.*;
import java.time.Instant;
import java.io.IOException;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.event.entity.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.command.*;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

public final class ElitePlugin extends JavaPlugin implements Listener {
    private static final class State {
        final Evidence evidence=new Evidence();
        final EnumMap<Evidence.Kind,Long> alerts=new EnumMap<>(Evidence.Kind.class);
        final EnumMap<Evidence.Kind, ReviewFinding> review = new EnumMap<>(Evidence.Kind.class);
        Location last; long grace;
    }
    // One bounded summary per check; counts include qualifying findings before log cooldown.
    private record ReviewFinding(long count, double peak, Evidence.Finding latest, Instant time, int ping, double tps) {}
    private final Map<UUID,State> states=new HashMap<>();
    private long tick, lastSampleNanos;
    private final SuspicionBoard suspicions = new SuspicionBoard();
    private boolean suspicionEnabled, staffAlerts, removalNotices;
    private double suspicionThreshold;
    private long suspicionLifetime;
    private boolean healthy;
    private double maxSpeed, minTps, threshold;
    private int maxPing, cooldown, grace;
    private boolean combat, killAura;
    private Path log;
    @Override public void onEnable(){
        saveDefaultConfig(); migrateSettings(); getConfig().options().copyDefaults(true); saveConfig(); readSettings();
        log=getDataFolder().toPath().resolve("elite-violations.log");
        getServer().getPluginManager().registerEvents(this,this);
        getServer().getPluginManager().registerEvents(new KillAuraCheck(this), this);
        getServer().getScheduler().runTaskTimer(this,this::sample,1L,1L);
        getLogger().info("Elite active: alert only; private suspicion list. Use Elite alone while calibrating movement checks.");
    }
    // Preserve old thresholds and expiry while deliberately discarding the public broadcast option.
    private void migrateSettings(){
        var c=getConfig();
        for(String key:List.of("enabled","threshold","expiry-seconds")) {
            String old="bounty."+key, current="suspicion."+key;
            if(!c.contains(current,true)&&c.contains(old,true)) c.set(current,c.get(old));
        }
        if(c.contains("bounty",true)) c.set("bounty",null);
        // Convert legacy thresholds once, preserving relative severity. Keep point increments unchanged.
        if(c.getInt("score-scale",30)!=Evidence.MAX_SCORE || !c.contains("score-scale",true)) {
            for(String key:List.of("alert-score","suspicion.threshold")) {
                if(c.contains(key,true)) {
                    double old=c.getDouble(key,key.equals("alert-score")?6:24);
                    if(Double.isFinite(old) && old<=30) c.set(key,Math.max(0,old)*100.0/30.0);
                }
            }
            c.set("score-scale",Evidence.MAX_SCORE);
        }
    }
    private void readSettings(){
        maxSpeed=Math.max(10.5,getConfig().getDouble("max-speed-bps",10.5));
        minTps=Math.max(1,Math.min(20,getConfig().getDouble("min-tps",18)));
        threshold=Math.max(2,Math.min(Evidence.MAX_SCORE,getConfig().getDouble("alert-score",20)));
        maxPing=Math.max(0,getConfig().getInt("max-ping-ms",180));
        cooldown=Math.max(20,getConfig().getInt("alert-cooldown-ticks",100));
        grace=Math.max(20,getConfig().getInt("movement-grace-ticks",80));
        combat=getConfig().getBoolean("combat-enabled",true);
        killAura=getConfig().getBoolean("killaura-enabled",true);
        suspicionEnabled=getConfig().getBoolean("suspicion.enabled",true);
        staffAlerts=getConfig().getBoolean("staff-alerts",false);
        removalNotices=getConfig().getBoolean("announce-removals",true);
        suspicionThreshold=Math.max(threshold, Math.min(Evidence.MAX_SCORE, getConfig().getDouble("suspicion.threshold",80)));
        suspicionLifetime=20L * Math.max(30, Math.min(86400, getConfig().getInt("suspicion.expiry-seconds",600)));
    }
    private State state(Player p){return states.computeIfAbsent(p.getUniqueId(),id->{State s=new State();s.grace=tick+grace;return s;});}
    private void protect(Player p){State s=state(p);s.grace=tick+grace;s.last=null;s.evidence.resetMotion();s.evidence.resetCombat();suspicions.interrupt(p.getUniqueId());}
    @EventHandler public void join(PlayerJoinEvent e){protect(e.getPlayer());}
    @EventHandler public void quit(PlayerQuitEvent e){states.remove(e.getPlayer().getUniqueId());suspicions.interrupt(e.getPlayer().getUniqueId());}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void teleport(PlayerTeleportEvent e){protect(e.getPlayer());}
    @EventHandler public void respawn(PlayerRespawnEvent e){protect(e.getPlayer());}
    @EventHandler public void world(PlayerChangedWorldEvent e){protect(e.getPlayer());}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void velocity(PlayerVelocityEvent e){protect(e.getPlayer());}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void damage(EntityDamageEvent e){if(e.getEntity() instanceof Player p) protect(p);}
    private boolean basicExempt(Player p){return !healthy || p.getPing()>maxPing || p.isDead() || p.getGameMode()!=GameMode.SURVIVAL && p.getGameMode()!=GameMode.ADVENTURE;}
    private boolean special(Block b){String n=b.getType().name();return n.contains("TRAPDOOR")||n.contains("FENCE")||n.contains("WALL")||n.contains("STAIR")||n.contains("SLAB")||n.contains("CARPET")||n.contains("SNOW")||n.contains("ICE")||n.contains("SLIME")||n.contains("HONEY")||n.contains("WEB")||n.contains("LADDER")||n.contains("VINE")||n.contains("SCAFFOLD")||n.contains("BUBBLE_COLUMN")||n.contains("WATER")||n.contains("LAVA")||n.contains("POWDER_SNOW")||n.contains("PISTON")||n.contains("BED")||n.contains("SOUL_");}
    private boolean environment(Location l){for(double x:new double[]{-.31,0,.31})for(double z:new double[]{-.31,0,.31})
            for(double y:new double[]{-.30,0,1})if(special(l.clone().add(x,y,z).getBlock()))return true;
        return false;}
    // Conservative support test: any nearby non-passable block just below the feet.
    private boolean supported(Location l){
        for(double x:new double[]{-.32,0,.32})for(double z:new double[]{-.32,0,.32})
            for(double y:new double[]{-.15,-.35})if(!l.clone().add(x,y,z).getBlock().isPassable())return true;
        return false;
    }
    private void sample(){
        long nanos=System.nanoTime();
        boolean stalled=lastSampleNanos!=0 && nanos-lastSampleNanos>125_000_000L;
        lastSampleNanos=nanos;
        tick++; if(tick%20==0)suspicions.expire(tick); healthy=!stalled && getServer().getTPS()[0]>=minTps;
        for(Player p:Bukkit.getOnlinePlayers()){
            State s=state(p); Location now=p.getLocation(), old=s.last; s.last=now;
            if(old==null||old.getWorld()!=now.getWorld()){s.evidence.resetMotion();suspicions.interrupt(p.getUniqueId());continue;}
            boolean specialMotion=p.getAllowFlight()||p.isFlying()||p.isGliding()||p.isRiptiding()||p.isSwimming()||p.isInWater()||p.isInsideVehicle()||p.hasPotionEffect(PotionEffectType.LEVITATION)||p.hasPotionEffect(PotionEffectType.SLOW_FALLING)||p.hasPotionEffect(PotionEffectType.JUMP_BOOST)||environment(now)||environment(old);
            if(specialMotion || basicExempt(p)) s.grace=tick+grace;
            if(basicExempt(p))s.evidence.resetCombat();
            if(specialMotion || basicExempt(p) || tick<s.grace)suspicions.interrupt(p.getUniqueId());
            PotionEffect speed=p.getPotionEffect(PotionEffectType.SPEED);
            double limit=maxSpeed*(speed==null?1:1+0.20*(speed.getAmplifier()+1))*Math.max(1,p.getWalkSpeed()/0.2);
            for(Evidence.Finding f:s.evidence.motion(now.getX()-old.getX(),now.getY()-old.getY(),now.getZ()-old.getZ(),supported(now)||supported(old),basicExempt(p)||specialMotion||tick<s.grace,limit,threshold)) report(p,s,f);
        }
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void attack(EntityDamageByEntityEvent e){
        if(!combat||!(e.getDamager() instanceof Player p)||!(e.getEntity() instanceof LivingEntity)||e.getCause()!=EntityDamageEvent.DamageCause.ENTITY_ATTACK)return;
        State s=state(p); if(basicExempt(p)){s.evidence.resetCombat();return;}
        for(Evidence.Finding f:s.evidence.attack(tick,threshold))report(p,s,f);
    }
    void observeKillAura(Player p, UUID target, long nanos) {
        if(!combat || !killAura) return;
        State s=state(p);
        if(basicExempt(p)){s.evidence.resetCombat();return;}
        for(Evidence.Finding f:s.evidence.killAura(tick,nanos,target,threshold)) report(p,s,f);
    }
    private void report(Player p,State s,Evidence.Finding f){
        ReviewFinding old = s.review.get(f.kind());
        s.review.put(f.kind(), new ReviewFinding(old == null ? 1 : old.count()+1,
            Math.max(f.score(), old == null ? 0 : old.peak()), f, Instant.now(), p.getPing(), getServer().getTPS()[0]));
        if (suspicionEnabled && suspicions.observe(p.getUniqueId(),p.getName(),f,tick,suspicionThreshold,suspicionLifetime)) {
            String message = "[Elite] " + p.getName() + " added to the private suspicion list: " + reason(f.kind()) + ". Unverified; staff may use /suspicionlist.";
            notifyStaff(message);
            getLogger().info("Suspicion listed: " + p.getName() + " " + f.kind() + " score=" + f.score() + "/100");
        }
        if(tick-s.alerts.getOrDefault(f.kind(),-100000L)<cooldown)return;
        s.alerts.put(f.kind(),tick);
        String line=String.format(Locale.ROOT,"%s %s uuid=%s %s score=%.1f/100 observed=%.3f ping=%d tps=%.1f%s",Instant.now(),p.getName(),p.getUniqueId(),f.kind(),f.score(),f.observed(),p.getPing(),getServer().getTPS()[0],f.kind().combatOnly()?" heuristic-only":"");
        getLogger().warning(line);
        notifyStaff("[Elite] "+line);
        try{Files.writeString(log,line+System.lineSeparator(),StandardOpenOption.CREATE,StandardOpenOption.APPEND);}catch(IOException ex){getLogger().log(Level.WARNING,"Could not append evidence log",ex);}
    }
    private String reason(Evidence.Kind kind) {
        return switch(kind) {
            case SPEED -> "Speed";
            case FLIGHT_ASCEND -> "Flight ascent";
            case FLIGHT_HOVER -> "Hovering";
            case COMBAT_TIMING -> "Combat timing";
            case KILLAURA -> "KillAura regular timing";
            case KILLAURA_TARGET -> "KillAura target switching";
        };
    }
    private void notifyStaff(String message) {
        if(staffAlerts) for(Player staff:Bukkit.getOnlinePlayers())
            if(staff.hasPermission("acelite.alert")) staff.sendMessage(message);
    }
    // Change the actual kick leave message, not the evidence event. If the kick is
    // cancelled, Paper does not send the kick leave message.
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    @SuppressWarnings("deprecation")
    public void removal(PlayerKickEvent e) {
        if(!removalNotices || e.isCancelled()) return;
        Player p=e.getPlayer();
        boolean banned=p.isBanned() || "BANNED".equals(e.getCause().name());
        e.setLeaveMessage(ChatColor.RED + "[Server] " + p.getName() + (banned ? " was banned from the server." : " was kicked from the server."));
    }
    private void help(CommandSender sender){
        sender.sendMessage(ChatColor.GOLD + "=== AntiCheatElite 0.6.7 | How it works ===");
        sender.sendMessage("The system checks unusual speed, flight, hovering, combat timing and possible KillAura patterns.");
        sender.sendMessage("It considers lag, environmental effects, teleportation and knockback to reduce false positives.");
        sender.sendMessage("Repeated suspicious movement can be recorded privately for staff review. Suspicion is not proof of cheating.");
        sender.sendMessage("The plugin does not automatically kick or ban players. Staff review evidence before taking action.");
        sender.sendMessage("Suspicion is never announced publicly. Actual server kicks or online bans may be announced.");
        sender.sendMessage("/achelp - show this help menu.");
        if(canView(sender)) sender.sendMessage("/suspicionlist - see recent high-suspicion players.");
        if(sender.hasPermission("acelite.admin")) {
            sender.sendMessage("/acelite status - check the plugin version and active detections.");
            sender.sendMessage("/acscreen <player> - see scores, evidence, staff notes and review recommendation.");
            sender.sendMessage("/acscore - explain the 0-100 scores.");
            sender.sendMessage("/acelite clear <player> - reset one player's scores and list entry; keep notes and logs.");
            sender.sendMessage("/suspicionlist clear - clear the list and everyone's movement scores; keep combat scores and notes.");
            sender.sendMessage("/acelite reload - reload settings and reset live scores and list, keep notes and logs.");
            sender.sendMessage("/acnote <player> <note> - save a private staff observation.");
            sender.sendMessage("/acnotes <player> - read the latest 10 staff notes, newest first.");
            sender.sendMessage("Staff notes also appear in player screening. Notes never change scores or automatically punish players.");
        }
    }
    private StaffNotes notes() { return new StaffNotes(getDataFolder().toPath().resolve("staff-notes")); }
    private record NoteTarget(UUID id, String name) {}
    // Resolve online players first, then exact names in the server's known offline player records.
    private NoteTarget noteTarget(CommandSender sender, String name) {
        for(Player p:Bukkit.getOnlinePlayers()) if(p.getName().equalsIgnoreCase(name)) return new NoteTarget(p.getUniqueId(),p.getName());
        NoteTarget found=null;
        for(OfflinePlayer p:Bukkit.getOfflinePlayers()) {
            if(p.getName()==null || !p.getName().equalsIgnoreCase(name)) continue;
            if(found!=null && !found.id().equals(p.getUniqueId())) {
                sender.sendMessage("Multiple known players match that name. Ask the intended player to join before adding or viewing notes."); return null;
            }
            found=new NoteTarget(p.getUniqueId(),p.getName());
        }
        if(found==null) sender.sendMessage("Unknown player: " + name + ". Use the exact name of a player known to this server.");
        return found;
    }
    private void showNotes(CommandSender sender, UUID id, String name, int limit) {
        try {
            StaffNotes.Page page=notes().recent(id,limit);
            sender.sendMessage("=== Private staff notes: " + name + " (" + page.total() + " total) ===");
            if(page.total()==0) sender.sendMessage("No staff notes saved.");
            else {
                for(String line:page.lines()) sender.sendMessage(line);
                if(page.total()>limit) sender.sendMessage("Showing latest " + limit + "; full history in staff-notes/" + id + ".txt.");
            }
            sender.sendMessage("Staff observations, not automated evidence; do not affect suspicion scores.");
        } catch(IOException ex) { sender.sendMessage("Could not read staff notes. Check server logs."); getLogger().log(Level.WARNING,"Could not read staff notes for " + id,ex); }
    }
    private void addNote(CommandSender sender, NoteTarget target, String text) {
        try {
            notes().add(target.id(),target.name(),sender.getName(),text);
            sender.sendMessage("Staff note saved for " + target.name() + ". View with /acnotes " + target.name() + ".");
            getLogger().info("Staff note added by " + sender.getName() + " for " + target.name() + " uuid=" + target.id());
        } catch(IllegalArgumentException ex) { sender.sendMessage(ex.getMessage()); }
        catch(IOException ex) { sender.sendMessage("Could not save staff note. Check server logs."); getLogger().log(Level.WARNING,"Could not save staff note for " + target.id(),ex); }
    }

    private String severity(double score) {
        if(score>=100) return "CRITICAL - maximum suspicion";
        if(score>=suspicionThreshold) return "HIGH - review evidence";
        if(score>=threshold) return "ELEVATED - monitor";
        if(score>0) return "LOW - insufficient evidence";
        return "NONE - no current points";
    }
    private void scoringGuide(CommandSender sender) {
        sender.sendMessage(ChatColor.GOLD + "=== Elite | Staff scoring guide ===");
        sender.sendMessage("Scores are per player AND per check, from 0 to 100. They are not percentages or combined totals.");
        sender.sendMessage("0/100: NONE - no current points.");
        if(threshold>0) sender.sendMessage(String.format(Locale.ROOT,"Above 0 to below %.2f: LOW - insufficient evidence.",threshold));
        if(threshold<suspicionThreshold) sender.sendMessage(String.format(Locale.ROOT,"%.2f to below %.2f: ELEVATED - monitor and check logs.",threshold,suspicionThreshold));
        if(suspicionThreshold<100) sender.sendMessage(String.format(Locale.ROOT,"%.2f to below 100: HIGH - review evidence.",suspicionThreshold));
        sender.sendMessage(ChatColor.RED + "100/100: CRITICAL - maximum suspicion; strongest score, immediate staff review. Not conclusive proof of cheating.");
        sender.sendMessage("A suspicious speed evaluation adds 2; flight ascent, moving hover and combat timing add 1 per suspicious evaluation. Clean evaluations subtract 0.75; scores stay within 0-100.");
        sender.sendMessage("KillAura timing and target switching add 4 per qualifying pattern; irregular timing or clean target evaluations subtract 0.75. Combat heuristics cannot add a player to the list.");
        sender.sendMessage(String.format(Locale.ROOT,"List %s: movement score >= %.2f sustained for at least 40 ticks, 5 findings, no gap over 10 ticks. Entry lifetime: %d server ticks.",suspicionEnabled?"enabled":"disabled",suspicionThreshold,suspicionLifetime));
        sender.sendMessage("The list shows the recent peak, not necessarily the current score. Use /acscreen <player>, inspect elite-violations.log, check context and corroborate before kicking or banning. No automatic punishment.");
        sender.sendMessage("Use /suspicionlist to view entries and /acelite clear <player> to reset all six scores for one player. Use /suspicionlist clear to reset the entire list and active movement evidence. This guide is private.");
    }
    private boolean canView(CommandSender sender){return sender.hasPermission("acelite.suspicion") || sender.hasPermission("acelite.admin");}
    private void clearSuspicionList(CommandSender sender) {
        int removed = suspicions.ranked(tick).size();
        suspicions.clear();
        // Discard movement scores and sampling history, without affecting combat evidence.
        for (State s : states.values()) {
            s.evidence.resetMotion();
            s.alerts.keySet().removeIf(kind -> !kind.combatOnly());
            s.review.keySet().removeIf(kind -> !kind.combatOnly());
            s.last = null;
        }
        sender.sendMessage("Suspicion list cleared: " + removed + " entries removed. Active movement evidence reset; combat evidence and saved logs preserved.");
        getLogger().info("Suspicion list cleared by " + sender.getName() + ": " + removed + " entries removed.");
    }
    private void clearPlayer(CommandSender sender, String name) {
        Player online = Bukkit.getOnlinePlayers().stream().filter(p -> p.getName().equalsIgnoreCase(name)).findFirst().orElse(null);
        Optional<UUID> id = online != null ? Optional.of(online.getUniqueId()) : suspicions.dismiss(name,tick);
        if(id.isEmpty()) { sender.sendMessage("No online player or active suspicion entry found for " + name); return; }
        suspicions.clearPlayer(id.get());
        State old = states.remove(id.get());
        if(old!=null) { old.evidence.resetMotion(); old.evidence.resetCombat(); old.alerts.clear(); old.review.clear(); }
        if(online!=null) state(online); // new state with normal grace and no stale movement sample
        String actual = online!=null ? online.getName() : name;
        sender.sendMessage("Cleared " + actual + ": all six scores, session findings and suspicion entry reset. Other players and saved logs preserved.");
        getLogger().info("Individual evidence cleared by " + sender.getName() + ": " + actual + " uuid=" + id.get());
    }
    private String description(Evidence.Kind k) {
        return switch(k) {
            case SPEED -> "Sustained excessive horizontal movement";
            case FLIGHT_ASCEND -> "Sustained unsupported upward movement";
            case FLIGHT_HOVER -> "Sustained unsupported horizontal hovering";
            case COMBAT_TIMING -> "Unusually regular melee hit intervals";
            case KILLAURA -> "Repeated similar attack intervals";
            case KILLAURA_TARGET -> "Repeated rapid changes of attacked target";
        };
    }
    private String observed(Evidence.Finding f) {
        String unit = switch(f.kind()) {
            case SPEED -> "blocks per 20 ticks (slower half)";
            case FLIGHT_ASCEND -> "vertical blocks/tick";
            case FLIGHT_HOVER -> "hover ticks";
            case COMBAT_TIMING -> "interval standard deviation (ticks)";
            case KILLAURA -> "regular interval comparisons";
            case KILLAURA_TARGET -> "target changes";
        };
        return String.format(Locale.ROOT,"%.3f %s",f.observed(),unit);
    }
    private void screen(CommandSender sender, String name) {
        Player p = Bukkit.getOnlinePlayers().stream().filter(v -> v.getName().equalsIgnoreCase(name)).findFirst().orElse(null);
        if(p == null) {
            sender.sendMessage("Player not online: " + name + ". Live scores are session-only; review elite-violations.log for past evidence.");
            NoteTarget target=noteTarget(sender,name);
            if(target!=null) showNotes(sender,target.id(),target.name(),5);
            return;
        }
        State s = states.get(p.getUniqueId()); // Read only: inspection does not create or reset tracking state.
        double tps = getServer().getTPS()[0];
        int ping = p.getPing();
        boolean reliable = healthy && tps >= minTps && ping <= maxPing;
        boolean eligible = reliable && !basicExempt(p) && s != null && tick >= s.grace;
        Optional<SuspicionBoard.Entry> entry = suspicions.ranked(tick).stream().filter(e -> e.id().equals(p.getUniqueId())).findFirst();
        sender.sendMessage(ChatColor.GOLD + "=== ELITE PLAYER SCREEN: " + p.getName() + " ===");
        sender.sendMessage("UUID: " + p.getUniqueId() + " | Mode: " + p.getGameMode());
        sender.sendMessage(String.format(Locale.ROOT,"Ping: %d ms (max %d) | TPS: %.1f (min %.1f) | Server/connection: %s",ping,maxPing,tps,minTps,reliable?"within configured limits":"degraded or not sampled"));
        sender.sendMessage("Tracking: " + (s==null?"not yet sampled": "active session") + " | Movement grace: " + (s==null?"unknown":Math.max(0,s.grace-tick)+" ticks") + " | Combat: " + combat + " | KillAura: " + (combat&&killAura));
        sender.sendMessage(String.format(Locale.ROOT,"Alert threshold: %.1f/100 | High movement threshold: %.1f/100",threshold,suspicionThreshold));
        double highest=0;
        Evidence.Kind top=null;
        int highMovement=0;
        for(Evidence.Kind k:Evidence.Kind.values()) {
            double score=s==null?0:s.evidence.score(k);
            boolean enabled = !k.combatOnly() || (combat && (k==Evidence.Kind.COMBAT_TIMING || killAura));
            if(enabled && score>highest){highest=score;top=k;}
            if(!k.combatOnly() && score>=suspicionThreshold) highMovement++;
            ReviewFinding history=s==null?null:s.review.get(k);
            sender.sendMessage(String.format(Locale.ROOT,"%s: %s | %s%s",reason(k),s==null?"unavailable":String.format(Locale.ROOT,"%.1f/100 (%s)",score,severity(score)),description(k),!enabled?" [disabled]":k.combatOnly()?" [heuristic only]":""));
            if(history!=null) sender.sendMessage(String.format(Locale.ROOT,"  Findings: %d | Peak: %.1f/100 | Latest: %s at %s, score %.1f, ping %d, TPS %.1f",history.count(),history.peak(),observed(history.latest()),history.time(),history.latest().score(),history.ping(),history.tps()));
            else sender.sendMessage("  No qualifying alert-level findings in current tracking history.");
        }
        sender.sendMessage(s==null?"Overall suspicion: unavailable":String.format(Locale.ROOT,"Overall suspicion: %.1f/100 (%s%s). Highest active check, not a sum or probability.",highest,severity(highest),top==null?"":", "+reason(top)));
        sender.sendMessage(entry.map(e->String.format(Locale.ROOT,"Suspicion list: LISTED | %s peak %.1f/100 | expires in %d server ticks",reason(e.kind()),e.peak(),Math.max(0,e.expires()-tick))).orElse("Suspicion list: not listed"));
        if(s==null) sender.sendMessage("Recommendation: wait for tracking; no current evidence available.");
        else if(!eligible) sender.sendMessage("Recommendation: HOLD - connection, game mode, death or movement grace prevents a reliable current movement assessment.");
        else if(entry.isPresent() && s.evidence.score(entry.get().kind())>=suspicionThreshold) {
            sender.sendMessage("Recommendation: PRIORITY STAFF REVIEW - sustained high movement evidence and a confirmed suspicion-list entry. " + highMovement + " high movement check(s).");
            sender.sendMessage("Ban reasoning: possible repeated abnormal movement; verify actual gameplay, lag, effects and logs. Consider a ban only after independent corroboration and server-rule review.");
        } else if(highest>=threshold || entry.isPresent()) sender.sendMessage("Recommendation: MONITOR / REVIEW - alert-level or historical evidence, but no corroborated current high movement listing. Combat timing and KillAura are supporting evidence only.");
        else sender.sendMessage("Recommendation: NO CURRENT BASIS FOR A BAN - current scores below alert threshold; past evidence may still exist.");
        sender.sendMessage("History counts are alert-level findings before cooldown, not unique cheating incidents. History resets on disconnect/reload/individual clear; movement history also resets on list clear.");
        sender.sendMessage("No automatic punishment. A score of 100/100 is not proof. Private report; saved evidence: elite-violations.log.");
        showNotes(sender,p.getUniqueId(),p.getName(),5);
    }
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        String cmd=command.getName().toLowerCase(Locale.ROOT);
        if(cmd.equals("acnote") || cmd.equals("acnotes")) {
            if(!sender.hasPermission("acelite.admin")){sender.sendMessage("You do not have permission to use this staff command.");return true;}
            if(cmd.equals("acnote") && args.length<2 || cmd.equals("acnotes") && args.length!=1) return false;
            NoteTarget target=noteTarget(sender,args[0]);
            if(target!=null) {
                if(cmd.equals("acnote")) addNote(sender,target,String.join(" ",Arrays.copyOfRange(args,1,args.length)));
                else showNotes(sender,target.id(),target.name(),10);
            }
            return true;
        }
        if(cmd.equals("acscreen")) {
            if(!sender.hasPermission("acelite.admin")){sender.sendMessage("You do not have permission to use this staff command.");return true;}
            if(args.length!=1)return false;
            screen(sender,args[0]);return true;
        }
        if(cmd.equals("acscore")) {
            if(!sender.hasPermission("acelite.admin")){sender.sendMessage("You do not have permission to use this staff command.");return true;}
            if(args.length!=0)return false;
            scoringGuide(sender);return true;
        }
        if(cmd.equals("achelp")) {if(args.length!=0)return false;help(sender);return true;}
        if(cmd.equals("suspicionlist")) {
            if(args.length==1 && args[0].equalsIgnoreCase("clear")) {
                if(!sender.hasPermission("acelite.admin")){sender.sendMessage("You do not have permission to clear the suspicion list.");return true;}
                clearSuspicionList(sender);return true;
            }
            if(!canView(sender)){sender.sendMessage("The suspicion list is staff-only.");return true;}
            if(args.length!=0)return false;
            if(!suspicionEnabled){sender.sendMessage("The suspicion list is disabled.");return true;}
            List<SuspicionBoard.Entry> ranked=suspicions.ranked(tick);
            sender.sendMessage(ChatColor.GOLD + "=== ELITE SUSPICION LIST ===");
            if(ranked.isEmpty())sender.sendMessage(ChatColor.GRAY + "No recent high-suspicion players.");
            for(int i=0;i<Math.min(10,ranked.size());i++){
                SuspicionBoard.Entry e=ranked.get(i);
                sender.sendMessage(ChatColor.YELLOW + String.format(Locale.ROOT,"#%d %s - %.1f/100 points (%s) | %s",i+1,e.name(),e.peak(),reason(e.kind()),severity(e.peak())));
            }
            if(ranked.size()>10)sender.sendMessage(ChatColor.GRAY + "Showing top 10 of " + ranked.size());
            sender.sendMessage(ChatColor.GRAY + "Sustained recent suspicion; not confirmed cheating. No automatic punishment.");
            return true;
        }
        if(!cmd.equals("acelite"))return false;
        if(!sender.hasPermission("acelite.admin")){sender.sendMessage("You do not have permission to use this staff command.");return true;}
        if(args.length==1&&args[0].equalsIgnoreCase("reload")){reloadConfig();migrateSettings();saveConfig();readSettings();states.clear();suspicions.clear();sender.sendMessage("Elite settings reloaded; evidence and suspicion list cleared.");return true;}
        if(args.length==2&&args[0].equalsIgnoreCase("clear")){
            clearPlayer(sender,args[1]);return true;
        }
        if(args.length==1&&args[0].equalsIgnoreCase("status")){sender.sendMessage("Elite v0.6.7 | alert only | score-scale=100 | tracked="+states.size()+" | healthy="+healthy+" | combat="+combat+" | killaura="+(combat&&killAura)+" | suspicion="+suspicionEnabled+" | listed="+suspicions.ranked(tick).size());return true;}
        return false;
    }
}

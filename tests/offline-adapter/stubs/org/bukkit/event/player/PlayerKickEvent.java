package org.bukkit.event.player;
public class PlayerKickEvent { public enum Cause { BANNED, KICK_COMMAND, UNKNOWN } public org.bukkit.entity.Player getPlayer(){return null;} public boolean isCancelled(){return false;} public Cause getCause(){return Cause.UNKNOWN;} public void setLeaveMessage(String s){} }

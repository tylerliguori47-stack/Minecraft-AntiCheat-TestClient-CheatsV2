package org.bukkit.command;
public interface CommandSender { String getName(); boolean hasPermission(String p); void sendMessage(String s); }

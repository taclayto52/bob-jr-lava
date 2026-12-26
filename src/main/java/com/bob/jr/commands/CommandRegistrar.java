package com.bob.jr.commands;

import com.bob.jr.interfaces.ApplicationCommandInterface;
import discord4j.discordjson.json.ApplicationCommandRequest;

import java.util.List;
import java.util.Map;

public interface CommandRegistrar {

    /**
     * Slash commands as they should appear in Discord.
     */
    List<ApplicationCommandRequest> getApplicationCommandRequests();

    /**
     * What each slash command does, by name.
     */
    Map<String, ApplicationCommandInterface> getApplicationCommandInterfaces();

}

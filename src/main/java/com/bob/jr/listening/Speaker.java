package com.bob.jr.listening;

import discord4j.common.util.Snowflake;

public record Speaker(Snowflake guildId, Snowflake userId) {
}

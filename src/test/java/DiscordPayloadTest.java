import com.fasterxml.jackson.core.JsonProcessingException;
import discord4j.common.JacksonResources;
import discord4j.discordjson.json.ChannelData;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Discord sends explicit nulls for unset channel fields. If one channel can't be parsed, its whole server is dropped.
 */
public class DiscordPayloadTest {

    private static ChannelData parse(final String json) throws JsonProcessingException {
        return JacksonResources.create().getObjectMapper().readValue(json, ChannelData.class);
    }

    @Test
    public void textChannelOutsideACategoryParses() throws JsonProcessingException {
        final ChannelData channel = parse("""
                {"id":"100","type":0,"name":"general","position":0,"flags":0,"nsfw":false,"rate_limit_per_user":0,
                 "permission_overwrites":[],"last_message_id":"200","version":1,
                 "topic":null,"theme_color":null,"parent_id":null,"icon_emoji":{"id":null,"name":"x"}}
                """);

        assertEquals(100L, channel.id().asLong());
        assertTrue(channel.parentId().get().isEmpty());
    }

    @Test
    public void voiceChannelWithUnsetFieldsParses() throws JsonProcessingException {
        final ChannelData channel = parse("""
                {"id":"101","type":2,"name":"voice","position":1,"flags":0,"nsfw":false,"rate_limit_per_user":0,
                 "permission_overwrites":[],"last_message_id":null,"parent_id":"300","version":1,
                 "bitrate":64000,"user_limit":0,"rtc_region":null,"status":null,"theme_color":null,
                 "voice_background_display":null,"voice_hangout":null,"application_id":null,
                 "icon_emoji":{"id":null,"name":"x"}}
                """);

        assertEquals(101L, channel.id().asLong());
    }
}

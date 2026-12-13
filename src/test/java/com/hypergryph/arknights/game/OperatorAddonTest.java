package com.hypergryph.arknights.game;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.hypergryph.arknights.ArknightsApplication;
import com.hypergryph.arknights.GlobalExceptionHandler;
import com.hypergryph.arknights.core.pojo.Account;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OperatorAddonTest {
    private static final String UNLOCK = "/charBuild/addonStory/unlock";
    private static final String START = "/charBuild/addonStage/battleStart";
    private static final String STORY = """
            {"charId":"char_222_bpipe","storyId":"story_bpipe_set_1"}
            """;
    private static final String STAGE = """
            {"charId":"char_222_bpipe","stageId":"mem_bpipe_1"}
            """;
    private final Account account = new Account();
    private final JdbcTemplate previous = ArknightsApplication.jdbcTemplate;
    private MockMvc mvc;
    private int writes;

    @BeforeEach void isolateSave() {
        account.setUid(77);
        account.setUser("{\"troop\":{}}");
        // Exercise the normal DAO serialization and reload the saved JSON on every request.
        ArknightsApplication.jdbcTemplate = new JdbcTemplate() {
            @Override @SuppressWarnings({"unchecked", "deprecation"})
            public <T> List<T> query(String sql, Object[] args, RowMapper<T> mapper) {
                assertEquals("test-secret", args[0]);
                return List.of((T) account);
            }

            @Override public int update(String sql, Object... args) {
                assertEquals(account.getUid(), args[1]);
                account.setUser((String) args[0]);
                writes++;
                return 1;
            }
        };
        mvc = MockMvcBuilders.standaloneSetup(new charBuild())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @AfterEach void restoreDao() {
        ArknightsApplication.jdbcTemplate = previous;
    }

    private JSONObject send(String url, String body) throws Exception {
        byte[] bytes = mvc.perform(post(url).header("secret", "test-secret")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        return JSON.parseObject(bytes, JSONObject.class);
    }

    private JSONObject saved() {
        return JSON.parseObject(account.getUser()).getJSONObject("troop")
                .getJSONObject("addon").getJSONObject("char_222_bpipe");
    }

    @Test void unlockFirstRecordWithoutAddonAndReturnSavedDelta() throws Exception {
        JSONObject response = send(UNLOCK, STORY);
        JSONObject delta = response.getJSONObject("playerDataDelta");
        JSONObject record = saved().getJSONObject("story").getJSONObject("story_bpipe_set_1");
        assertTrue(record.getLongValue("fts") > 0);
        assertEquals(record.getLong("fts"), record.getLong("rts"));
        assertEquals(saved(), delta.getJSONObject("modified").getJSONObject("troop")
                .getJSONObject("addon").getJSONObject("char_222_bpipe"));
        assertTrue(delta.getJSONObject("deleted").isEmpty());
    }

    @Test void retryPreservesOriginalTimesOtherStoriesAndStage() throws Exception {
        account.setUser("{troop:{addon:{char_222_bpipe:{story:{story_bpipe_set_1:{fts:11,rts:22},"
                + "other:{fts:33}},stage:{mem_bpipe_1:{state:3}}}}}}");
        JSONObject before = saved();
        send(UNLOCK, STORY);
        assertEquals(before, saved());
        send(START, STAGE);
        assertEquals(before, saved());
        assertEquals(0, writes);
    }

    @Test void firstParadoxSimulationAndStoryWorkInEitherOrder() throws Exception {
        for (boolean stageFirst : List.of(true, false)) {
            account.setUser("{troop:{addon:null}}");
            if (!stageFirst) send(UNLOCK, STORY);
            assertEquals("char_222_bpipe&mem_bpipe_1", send(START, STAGE).getString("battleId"));
            if (stageFirst) send(UNLOCK, STORY);
            assertEquals(1, saved().getJSONObject("stage").getJSONObject("mem_bpipe_1").getIntValue("state"));
            assertTrue(saved().getJSONObject("story").containsKey("story_bpipe_set_1"));
        }
    }

    @Test void repairNullStoryWithoutReplacingSiblingProgress() throws Exception {
        account.setUser("{troop:{addon:{char_222_bpipe:{story:null,stage:{previous:{state:3}}}}}}");
        send(UNLOCK, STORY);
        send(START, STAGE);
        assertEquals(3, saved().getJSONObject("stage").getJSONObject("previous").getIntValue("state"));
        assertTrue(saved().getJSONObject("story").containsKey("story_bpipe_set_1"));
    }

    @Test void missingIdsDoNotChangeSave() throws Exception {
        String before = account.getUser();
        assertNotEquals(0, send(UNLOCK, "{\"charId\":\"char_222_bpipe\"}").getIntValue("result"));
        assertNotEquals(0, send(START, "{\"stageId\":\"mem_bpipe_1\"}").getIntValue("result"));
        assertEquals(before, account.getUser());
    }

    @Test void doNotOverwriteUnrecognizedProgress() throws Exception {
        String before = "{troop:{addon:{char_222_bpipe:{story:[1,2,3]}}}}";
        account.setUser(before);
        assertNotEquals(0, send(UNLOCK, STORY).getIntValue("result"));
        assertEquals(before, account.getUser());
        assertEquals(0, writes);
    }
}

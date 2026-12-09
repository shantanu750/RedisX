package com.shantanu.redis;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RedisStoreStructuresTest {
    @Test void listOperationsPreserveOrder(){RedisStore s=new RedisStore();s.listPush("q",false,List.of("a","b"));s.listPush("q",true,List.of("x"));assertEquals(List.of("x","a","b"),s.listRange("q",0,-1));assertEquals("x",s.listPop("q",true));assertEquals("b",s.listPop("q",false));}
    @Test void hashOperationsAddAndReadFields(){RedisStore s=new RedisStore();assertEquals(2,s.hashSet("user",Map.of("name","Ada","city","London")));assertEquals("Ada",s.hashGet("user","name"));assertEquals(2,s.hashGetAll("user").size());assertEquals(0,s.hashSet("user",Map.of("name","Grace")));}
    @Test void setOperationsCountUniqueMembers(){RedisStore s=new RedisStore();assertEquals(2,s.setAdd("tags",List.of("java","db","java")));assertEquals(Set.of("java","db"),s.setMembers("tags"));assertEquals(1,s.setRemove("tags",List.of("db")));}
    @Test void sortedSetReturnsMembersByScore(){RedisStore s=new RedisStore();s.sortedSetAdd("scores",Map.of("Ada",9.0,"Linus",7.5,"Grace",10.0));assertEquals(List.of("Linus","Ada","Grace"),s.sortedSetRange("scores",0,-1));}
    @Test void wrongTypeOperationIsRejected(){RedisStore s=new RedisStore();s.set("k","v");assertThrows(IllegalArgumentException.class,()->s.listRange("k",0,-1));}
    @Test void snapshotSurvivesRestart(@TempDir Path dir){Path dump=dir.resolve("dump.json");RedisStore first=new RedisStore(dump);first.set("city","Hyderabad");first.listPush("queue",false,List.of("one","two"));first.sortedSetAdd("scores",Map.of("Ada",9.0,"Linus",7.5,"Grace",10.0));first.hashSet("user",Map.of("name","Ada","city","London"));first.setAdd("tags",List.of("java","db"));RedisStore second=new RedisStore(dump);assertEquals("Hyderabad",second.get("city"));assertEquals(List.of("one","two"),second.listRange("queue",0,-1));assertEquals(List.of("Linus","Ada","Grace"),second.sortedSetRange("scores",0,-1));assertEquals("Ada",second.hashGet("user","name"));assertEquals("London",second.hashGet("user","city"));assertEquals(Set.of("java","db"),second.setMembers("tags"));}
}

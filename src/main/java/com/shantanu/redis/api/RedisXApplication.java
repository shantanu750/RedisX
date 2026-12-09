package com.shantanu.redis.api;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import com.shantanu.redis.RedisStore;
@SpringBootApplication(scanBasePackages="com.shantanu.redis")
public class RedisXApplication {
    public static void main(String[] args){SpringApplication.run(RedisXApplication.class,args);}
    @Bean RedisStore redisStore(@Value("${redisx.persistence.file:data/redisx-dump.json}") String file){return new RedisStore(Path.of(file));}
}

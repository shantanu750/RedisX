package com.shantanu.redis.oracle;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@Profile("oracle")
public class OracleAuditService {
    private final JdbcTemplate jdbc;
    public OracleAuditService(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public void record(String command){jdbc.update("INSERT INTO REDISX_AUDIT (COMMAND_TEXT) VALUES (?)",command.length()>1000?command.substring(0,1000):command);}
}

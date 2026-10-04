package com.everyarrow.dittoe.io;

import com.everyarrow.dittoe.io.api.servers.bigquery.BigQueryServer;
import com.everyarrow.dittoe.io.api.servers.bigquery.writer.strategy.DataStoreStrategy;
import com.everyarrow.dittoe.io.database.servers.postgresql.PostgreSQLServer;
import com.everyarrow.dittoe.io.database.servers.jdbc.writer.strategy.InsertStrategy;
import com.everyarrow.dittoe.io.file.servers.s3.S3Server;
import com.everyarrow.dittoe.io.file.servers.s3.writer.strategy.CSVWriteStrategy;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FieldNameRulesTest {
    @Test
    void bigQueryPreservesFlexibleNamesButRejectsDotsAndUnsupportedSymbols() throws Exception {
        var rules = new BigQueryServer(false).getNewTargetDefinition(DataStoreStrategy.class).orElseThrow().fieldNameRules();
        for (String name : new String[] {"Emp-StartDate", "Name_Prefix", "客户", "e\u0301", "𐐀", "a b", "a%b"}) {
            assertDoesNotThrow(() -> rules.validate(name));
        }
        for (String name : new String[] {"Emp.StartDate", "Name.Prefix", "a/b", "a`b", "a\u0000b", "a😀b"}) {
            assertThrows(TargetDefinitionException.class, () -> rules.validate(name));
        }
    }

    @Test
    void quotedPostgresAndCsvNamesKeepDots() throws Exception {
        var postgres = new PostgreSQLServer(false).getNewTargetDefinition(InsertStrategy.class).orElseThrow().fieldNameRules();
        assertDoesNotThrow(() -> postgres.validate("Emp.StartDate"));
        assertThrows(TargetDefinitionException.class, () -> postgres.validate("a\u0000b"));
        var csv = new S3Server(false).getNewTargetDefinition(CSVWriteStrategy.class).orElseThrow().fieldNameRules();
        assertDoesNotThrow(() -> csv.validate("Emp.StartDate"));
    }
}

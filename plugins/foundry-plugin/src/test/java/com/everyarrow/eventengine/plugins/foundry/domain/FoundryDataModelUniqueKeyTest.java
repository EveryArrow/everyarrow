package com.everyarrow.eventengine.plugins.foundry.domain;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FoundryDataModelUniqueKeyTest {
    @Test
    void preservesExplicitKeysAndInfersForeignKeyTargetsForLegacyModels() throws Exception {
        var tables = JsonParser.parseString("""
                [
                  {
                    "name": "season",
                    "columns": [
                      {"name": "season_id", "type": "uuid"},
                      {"name": "league_id", "type": "uuid"}
                    ],
                    "unique_constraints": [["league_id"]]
                  },
                  {
                    "name": "season_team",
                    "columns": [
                      {"name": "season_id", "type": "uuid"},
                      {"name": "league_id", "type": "uuid"}
                    ],
                    "foreign_keys": [{
                      "columns": ["season_id", "league_id"],
                      "references": {
                        "table": "season",
                        "columns": ["season_id", "league_id"]
                      }
                    }]
                  }
                ]
                """).getAsJsonArray();

        var uniqueKeys = FoundryDataModelMaterializer.materializedUniqueKeys(tables);

        assertEquals(2, uniqueKeys.get("season").size());
        assertEquals("[\"league_id\"]", uniqueKeys.get("season").get(0).toString());
        assertEquals("[\"season_id\",\"league_id\"]",
                uniqueKeys.get("season").get(1).toString());
    }
}

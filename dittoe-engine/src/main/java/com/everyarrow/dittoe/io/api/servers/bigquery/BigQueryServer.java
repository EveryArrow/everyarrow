package com.everyarrow.dittoe.io.api.servers.bigquery;

import org.everyarrow.dittoe.schema.Field;
import com.everyarrow.dittoe.io.OrchestrationMetadataProvider;
import com.everyarrow.dittoe.io.NewTargetDefinition;
import com.everyarrow.dittoe.io.FieldNameRules;
import com.everyarrow.dittoe.io.ObjectNameRules;
import com.everyarrow.dittoe.io.TargetDefinitionException;
import com.everyarrow.dittoe.io.NewTargetDefinitionProvider;
import com.everyarrow.dittoe.io.ResourceIdentityProvider;
import com.everyarrow.dittoe.io.QualifiedResourceFieldProvider;
import com.everyarrow.dittoe.io.QualifiedResourceIdentity;
import com.everyarrow.dittoe.io.ProgressResourceCatalog;
import com.everyarrow.dittoe.io.ResourceDiscoveryProgress;
import com.everyarrow.dittoe.io.ResourcePresentation;
import com.everyarrow.dittoe.io.ResourcePropertyDescriptor;
import com.everyarrow.dittoe.io.TargetPropertyDescriptor;
import com.everyarrow.dittoe.io.TargetPropertyInputType;
import com.everyarrow.dittoe.io.TargetResourceDefinition;
import com.everyarrow.dittoe.io.WriteStrategy;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.cloud.bigquery.*;
import com.everyarrow.dittoe.io.api.APIServer;
import com.everyarrow.dittoe.io.api.servers.bigquery.reader.BigQueryReader;
import com.everyarrow.dittoe.io.api.servers.bigquery.writer.BigQueryWriter;
import com.everyarrow.dittoe.io.api.servers.bigquery.writer.strategy.BigQueryWriteStrategy;
import com.everyarrow.dittoe.pipelines.execution.abstraction.ExecutionException;
import com.everyarrow.dittoe.utility.security.SqlSafety;
import org.everyarrow.dittoe.schema.DataType;
import org.everyarrow.dittoe.schema.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.*;
import java.util.stream.Collectors;

import static com.everyarrow.utilities.property.PropertyManagement.validateProperties;

/**
 * Abstract class representing a JDBC-based database server.
 * It provides functionality to test the connection and retrieve resources (tables and columns).
 */
public class BigQueryServer extends APIServer implements BigQueryServerConnector, OrchestrationMetadataProvider,
        ResourceIdentityProvider, NewTargetDefinitionProvider, QualifiedResourceFieldProvider, ProgressResourceCatalog {
    private static final ResourcePresentation RESOURCE_PRESENTATION = new ResourcePresentation(
            "Table",
            List.of(new ResourcePropertyDescriptor("dataset", "Dataset", true))
    );
    public static final ObjectNameRules DATASET_NAME_RULES = new ObjectNameRules(
            1, 1024, "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_",
            "Use 1–1024 letters, numbers, or underscores; hyphens are not allowed.");
    // Dataset provisioning belongs to platform setup; wizard definitions create tables only.
    private static final NewTargetDefinition NEW_TABLE_DEFINITION = new NewTargetDefinition(
            "Table",
            List.of(new TargetPropertyDescriptor("dataset", "Dataset", TargetPropertyInputType.SELECT, true, DATASET_NAME_RULES)), null, null,
            new FieldNameRules("[\\p{L}\\p{N}\\p{Pc}\\p{Pd}\\p{M}\\p{Z}\\x09-\\x0D\\x85&%=+:\\x27<>#|]"));
    private static final Map<DataType, StandardSQLTypeName> dataTypeToStandardSQLTypeMap = new LinkedHashMap<>();
    private static final Map<StandardSQLTypeName, DataType> standardSQLTypeToDataTypeMap = new LinkedHashMap<>();

    static {
        populateDataTypeConversionMap();
    }
    private final Logger logger = LoggerFactory.getLogger(this.getClass());
    private BigQuery bigQueryClient;

    public BigQueryServer(Boolean isSource) throws ExecutionException {
        super(isSource ? new BigQueryReader() : null, isSource ? null : new BigQueryWriter());

        if (isSource)
            this.getReader().setServer(this);
        else
            this.getWriter().setServer(this);
    }

    public static StandardSQLTypeName dataTypeToStandardSQLType(DataType dataType) {
        StandardSQLTypeName result = dataTypeToStandardSQLTypeMap.get(dataType);
        if (result == null) {
            throw new IllegalArgumentException("BigQuery does not support target datatype: " + dataType);
        }
        return result;
    }

    @Override
    public DataType targetDataType(DataType sourceType) {
        dataTypeToStandardSQLType(sourceType);
        return sourceType == DataType.XML ? DataType.String : sourceType;
    }

    public static DataType standardSQLTypeToDataType(StandardSQLTypeName standardSQLType) {
        return standardSQLTypeToDataTypeMap.get(standardSQLType);
    }

    @Override
    public ResourcePresentation getResourcePresentation() {
        return RESOURCE_PRESENTATION;
    }

    @Override
    public List<String> resourceIdentityPropertyKeys() {
        return List.of("dataset");
    }

    @Override
    public Optional<NewTargetDefinition> describeNewTargetDefinition(Class<? extends WriteStrategy> writeStrategyType) {
        return writeStrategyType != null && BigQueryWriteStrategy.class.isAssignableFrom(writeStrategyType)
                ? Optional.of(NEW_TABLE_DEFINITION)
                : Optional.empty();
    }

    @Override
    public TargetResourceDefinition validateTargetDefinition(
            Class<? extends WriteStrategy> writeStrategyType,
            TargetResourceDefinition definition) {
        TargetResourceDefinition validated = NewTargetDefinitionProvider.super
                .validateTargetDefinition(writeStrategyType, definition);
        SqlSafety.requireSafeIdentifierSegment(validated.resourceName(), "BigQuery table");
        validateTargetDataset(validated.resourceProperties());
        return validated;
    }

    @Override
    public List<String> discoverTargetPropertyOptions(String propertyKey) {
        if (!"dataset".equals(propertyKey)) {
            return NewTargetDefinitionProvider.super.discoverTargetPropertyOptions(propertyKey);
        }
        String project = getConnectionDetails().get("project");
        if (project == null || project.isBlank() || bigQueryClient == null) {
            throw new TargetDefinitionException("BigQuery connection must be initialized before listing datasets.");
        }
        try {
            Set<String> datasets = new TreeSet<>();
            for (Dataset dataset : bigQueryClient.listDatasets(project).iterateAll()) {
                datasets.add(dataset.getDatasetId().getDataset());
            }
            return List.copyOf(datasets);
        } catch (BigQueryException exception) {
            throw new TargetDefinitionException("Could not list BigQuery datasets. Check the saved connection permissions.", exception);
        }
    }

    @Override
    public void validateResourcePrerequisites(Resource resource) {
        if (resource == null || resource.getResourceProperties() == null) {
            throw new TargetDefinitionException("BigQuery resource requires a dataset.");
        }
        validateExistingDataset(resource.getResourceProperties().get("dataset"));
    }

    @Override
    public void validateResourcePrerequisites(Resource resource, boolean source) {
        if (source) {
            validateResourcePrerequisites(resource);
        } else {
            validateTargetDataset(resource.getResourceProperties());
        }
    }

    private void validateTargetDataset(Map<String, String> properties) {
        if (!"true".equals(properties.get("createDatasetIfMissing"))) {
            validateExistingDataset(properties.get("dataset"));
            return;
        }
        DATASET_NAME_RULES.validate(properties.get("dataset"), "Dataset");
        String location = properties.get("datasetLocation");
        if (location == null || !location.matches("[A-Za-z][A-Za-z0-9-]{0,62}")) {
            throw new TargetDefinitionException("Dataset location is required; enter a valid location such as US or us-central1.");
        }
        try {
            Dataset existing = bigQueryClient.getDataset(datasetId(properties));
            requireMatchingLocation(existing, location);
        } catch (BigQueryException exception) {
            throw new TargetDefinitionException("Could not verify the dataset. Check connection permissions.", exception);
        }
    }

    private DatasetId datasetId(Map<String, String> properties) {
        String project = getConnectionDetails().get("project");
        if (project == null || project.isBlank() || bigQueryClient == null) {
            throw new TargetDefinitionException("BigQuery connection requires a project before preparing a dataset.");
        }
        return DatasetId.of(project, properties.get("dataset"));
    }

    private static void requireMatchingLocation(Dataset dataset, String location) {
        if (dataset != null && (dataset.getLocation() == null || !location.equalsIgnoreCase(dataset.getLocation()))) {
            throw new TargetDefinitionException("The existing dataset has a different location. Select its location before running.");
        }
    }

    @Override
    public void prepareTargetResource(Resource resource) {
        Map<String, String> properties = resource.getResourceProperties();
        if (!"true".equals(properties.get("createDatasetIfMissing"))) {
            return;
        }
        validateTargetDataset(properties);
        DatasetId id = datasetId(properties);
        String location = properties.get("datasetLocation");
        try {
            if (bigQueryClient.getDataset(id) == null) {
                try {
                    bigQueryClient.create(DatasetInfo.newBuilder(id).setLocation(location).build());
                } catch (BigQueryException exception) {
                    if (exception.getCode() != 409) { throw exception; }
                }
            }
            Dataset existing = bigQueryClient.getDataset(id);
            if (existing == null) { throw new TargetDefinitionException("Dataset creation could not be verified."); }
            requireMatchingLocation(existing, location);
        } catch (BigQueryException exception) {
            throw new TargetDefinitionException("Could not create the dataset. Check its location and the connection's dataset creation permission.", exception);
        }
    }

    /** Read-only prerequisite check; defining a table never provisions a dataset. */
    public void validateExistingDataset(String dataset) {
        DATASET_NAME_RULES.validate(dataset, "Dataset");
        try {
            if (!datasetExists(dataset)) {
                throw new TargetDefinitionException("Dataset does not exist in the configured BigQuery project. Select an existing dataset.");
            }
        } catch (BigQueryException exception) {
            throw new TargetDefinitionException("Could not verify the BigQuery dataset. Check its existence and the connection permissions.", exception);
        }
    }

    protected boolean datasetExists(String dataset) {
        String project = getConnectionDetails().get("project");
        if (project == null || project.isBlank() || bigQueryClient == null) {
            throw new TargetDefinitionException("BigQuery connection must be initialized with a project before validating its dataset.");
        }
        return bigQueryClient.getDataset(DatasetId.of(project, dataset)) != null;
    }

    @Override
    public Optional<TargetResourceDefinition> suggestTargetDefinition(
            Class<? extends WriteStrategy> writeStrategyType,
            Resource sourceResource) {
        if (describeNewTargetDefinition(writeStrategyType).isEmpty() || sourceResource == null
                || sourceResource.getResourceName() == null || sourceResource.getResourceName().isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new TargetResourceDefinition(sourceResource.getResourceName(), Map.of()));
    }

    @Override
    public void init() throws ExecutionException {
        this.populateDataTypeConversionMap();

        validateProperties(this.getConnectionDetails(), "key");

        try {
            this.bigQueryClient = this.createBigQueryService();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        super.init();
    }

    public GoogleCredentials getCredentials() {
        try {
            return GoogleCredentials.fromStream(new ByteArrayInputStream(
                    Base64.getDecoder().decode(
                            this.getConnectionDetails().get("key")
                    )));
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public BigQuery createBigQueryService() throws Exception {
        return this.getRetry().execute(() -> BigQueryOptions
                .newBuilder()
                .setCredentials(this.getCredentials())
                .build()
                .getService()
        );
    }

    private static void populateDataTypeConversionMap() {
        dataTypeToStandardSQLTypeMap.put(DataType.String, StandardSQLTypeName.STRING);
        dataTypeToStandardSQLTypeMap.put(DataType.Integer, StandardSQLTypeName.INT64);
        dataTypeToStandardSQLTypeMap.put(DataType.Double, StandardSQLTypeName.FLOAT64);
        dataTypeToStandardSQLTypeMap.put(DataType.Decimal, StandardSQLTypeName.NUMERIC);
        dataTypeToStandardSQLTypeMap.put(DataType.Boolean, StandardSQLTypeName.BOOL);
        dataTypeToStandardSQLTypeMap.put(DataType.Date, StandardSQLTypeName.DATE);
        dataTypeToStandardSQLTypeMap.put(DataType.DateTime, StandardSQLTypeName.DATETIME);
        dataTypeToStandardSQLTypeMap.put(DataType.DateTimeWithTimeZone, StandardSQLTypeName.TIMESTAMP);
        dataTypeToStandardSQLTypeMap.put(DataType.Time, StandardSQLTypeName.TIME);
        dataTypeToStandardSQLTypeMap.put(DataType.TimeWithTimeZone, StandardSQLTypeName.TIME);
        dataTypeToStandardSQLTypeMap.put(DataType.UUID, StandardSQLTypeName.STRING);
        dataTypeToStandardSQLTypeMap.put(DataType.JSON, StandardSQLTypeName.JSON);
        dataTypeToStandardSQLTypeMap.put(DataType.JSONB, StandardSQLTypeName.JSON);
        dataTypeToStandardSQLTypeMap.put(DataType.Number, StandardSQLTypeName.NUMERIC);
        dataTypeToStandardSQLTypeMap.put(DataType.Bytes, StandardSQLTypeName.BYTES);
        dataTypeToStandardSQLTypeMap.put(DataType.XML, StandardSQLTypeName.STRING);

        dataTypeToStandardSQLTypeMap.forEach((key, value) -> standardSQLTypeToDataTypeMap.putIfAbsent(value, key));
    }

    public BigQuery getBigQueryClient() {
        return bigQueryClient;
    }

    public void setBigQueryClient(BigQuery bigQueryClient) {
        this.bigQueryClient = bigQueryClient;
    }

    public Logger getLogger() {
        return logger;
    }

    public String getSafeResourceName() {
        return SqlSafety.quoteBigQueryPath(
                getResource().getServer().getConnectionDetails().get("project"),
                getResource().getResourceProperties().get("dataset"),
                getResource().getResourceName());
    }

    public String escapeIdentifierName(String identifierName) {
        return SqlSafety.quoteBigQueryIdentifier(identifierName);
    }

    public String getDataTypeCast(DataType dataType) {
        return switch (dataType) {
            case String, UUID -> "::STRING";
            case Integer -> "::INT64";
            case Double -> "::FLOAT64";
            case Decimal, Number -> "::NUMERIC";
            case Boolean -> "::BOOL";
            case Date -> "::DATE";
            case DateTime -> "::DATETIME";
            case DateTimeWithTimeZone -> "::TIMESTAMP";
            case Time, TimeWithTimeZone -> "::TIME";
            case JSON, JSONB -> "::JSON";
            default -> "";
        };
    }

    private String buildAllPrimaryKeyQuery(String projectId) {
        StringBuilder queryBuilder = new StringBuilder();
        try {
            // Get all datasets in the project
            List<String> datasets = new ArrayList<>();
            for (Dataset dataset : this.getBigQueryClient().listDatasets(projectId).iterateAll()) {
                datasets.add(dataset.getDatasetId().getDataset());
            }

            if (datasets.isEmpty()) {
                return "SELECT NULL as table_schema, NULL as table_name, NULL as column_name, NULL as ordinal_position WHERE FALSE";
            }

            // Build UNION query for all datasets
            for (int i = 0; i < datasets.size(); i++) {
                if (i > 0) {
                    queryBuilder.append(" UNION ALL ");
                }

                String datasetName = datasets.get(i);
                String datasetPath = SqlSafety.quoteBigQueryPath(projectId, datasetName);
                queryBuilder.append(String.format("""
                        (
                        SELECT
                            k.table_schema,
                            k.table_name,
                            k.column_name,
                            k.ordinal_position
                        FROM %s.INFORMATION_SCHEMA.KEY_COLUMN_USAGE AS k
                        JOIN %s.INFORMATION_SCHEMA.TABLE_CONSTRAINTS AS c
                            ON k.constraint_name = c.constraint_name
                            AND k.constraint_schema = c.constraint_schema
                            AND k.table_name = c.table_name
                        WHERE c.constraint_type = 'PRIMARY KEY'
                        )
                        """, datasetPath, datasetPath));
            }

            queryBuilder.append(" ORDER BY table_schema, table_name, ordinal_position");

        } catch (Exception e) {
            logger.error("Error building primary key query", e);
            return "SELECT NULL as table_schema, NULL as table_name, NULL as column_name, NULL as ordinal_position WHERE FALSE";
        }

        return queryBuilder.toString();
    }

    private Map<String, List<String>> getAllPrimaryKeyColumns(String projectId) {
        Map<String, List<String>> allPrimaryKeyColumns = new HashMap<>();

        try {
            // Build query to get all primary key constraints across all datasets
            String primaryKeyQuery = buildAllPrimaryKeyQuery(projectId);

            if (primaryKeyQuery.contains("WHERE FALSE")) {
                logger.info("No datasets found for primary key query");
                return allPrimaryKeyColumns;
            }

            QueryJobConfiguration queryConfig = QueryJobConfiguration.newBuilder(primaryKeyQuery).build();
            TableResult result = this.getBigQueryClient().query(queryConfig);

            // Group results by table
            Map<String, List<String>> tempMap = new HashMap<>();
            for (FieldValueList row : result.iterateAll()) {
                String datasetName = row.get("table_schema").getStringValue();
                String tableName = row.get("table_name").getStringValue();
                String columnName = row.get("column_name").getStringValue();
                long ordinalPosition = row.get("ordinal_position").getLongValue();

                String tableKey = datasetName + "." + tableName;
                tempMap.computeIfAbsent(tableKey, k -> new ArrayList<>()).add(columnName + ":" + ordinalPosition);
            }

            // Sort columns by ordinal position and extract column names
            for (Map.Entry<String, List<String>> entry : tempMap.entrySet()) {
                List<String> sortedColumns = entry.getValue().stream().sorted((a, b) -> {
                    int posA = Integer.parseInt(a.split(":")[1]);
                    int posB = Integer.parseInt(b.split(":")[1]);
                    return Integer.compare(posA, posB);
                }).map(col -> col.split(":")[0]).collect(Collectors.toList());

                allPrimaryKeyColumns.put(entry.getKey(), sortedColumns);


            }
            logger.info("Retrieved primary key information for {} tables", allPrimaryKeyColumns.size());
        } catch (Exception e) {
            logger.warn("Failed to query all primary key constraints: {}", e.getMessage());
            // Return empty map rather than failing the entire operation
        }

        return allPrimaryKeyColumns;
    }

    @Override
    public List<Resource> getResources() {
        return getResources(progress -> { });
    }

    @Override
    public List<Resource> getResources(java.util.function.Consumer<ResourceDiscoveryProgress> progress) {
        try {
            List<Resource> resources = new LinkedList<>();
            String projectId = this.getConnectionDetails().get("project");
            BigQuery bigQuery = this.getBigQueryClient();

            progress.accept(new ResourceDiscoveryProgress("Discovering BigQuery datasets", 0));
            for (Dataset dataset : bigQuery.listDatasets(projectId).iterateAll()) {
                String datasetName = dataset.getDatasetId().getDataset();

                int counter = 1;
                // Iterate through all tables in the dataset
                progress.accept(new ResourceDiscoveryProgress("Listing tables in dataset " + datasetName, resources.size()));
                for (Table table : bigQuery.listTables(datasetName).iterateAll()) {
                    progress.accept(new ResourceDiscoveryProgress("Reading table metadata: " + datasetName + "." + table.getTableId().getTable(), resources.size()));
                    table = bigQuery.getTable(table.getTableId());
                    Resource resource = new Resource();
                    resource.setResourceID(counter++);
                    resource.setServer(this);
                    resource.getResourceProperties().put("dataset", datasetName);
                    String tableName = table.getTableId().getTable();
                    resource.setResourceName(tableName);

                    Schema schema = table.getDefinition().getSchema();

                    if (schema == null) {
                        this.getLogger().error("Schema not found for dataset: {} table {}", datasetName, tableName);
                        continue;
                    }

                    resources.add(resource);
                    progress.accept(new ResourceDiscoveryProgress("Discovered table: " + datasetName + "." + tableName, resources.size()));
                }
            }

            progress.accept(new ResourceDiscoveryProgress("BigQuery catalog loaded", resources.size()));
            return resources;
        } catch (Exception e) {
            throw new RuntimeException("Error occurred while retrieving resources", e);
        }
    }


    @Override
    public Optional<List<Field>> getResourceFields(QualifiedResourceIdentity identity) {
        if (!identity.identityProperties().keySet().equals(Set.of("dataset"))) {
            throw new IllegalArgumentException("BigQuery identity requires exactly dataset");
        }
        String dataset = identity.identityProperties().get("dataset");
        String project = getConnectionDetails().get("project");
        if (dataset == null || dataset.isBlank() || project == null || project.isBlank()) {
            throw new IllegalArgumentException("BigQuery project and dataset are required");
        }
        TableId tableId = TableId.of(project, dataset, identity.resourceName());
        // Provider/authentication errors propagate. Only absence is an empty result.
        Table table = getBigQueryClient().getTable(tableId);
        if (table == null || table.getDefinition().getSchema() == null) return Optional.empty();
        return Optional.of(List.copyOf(extractFieldsFromTable(table, identity.resourceName())));
    }

    @Override
    public Map<String, List<Field>> getResourcesFields(List<Resource> resources) {
        Map<String, List<Field>> result = new LinkedHashMap<>();
        if (resources == null || resources.isEmpty()) return result;
        Set<String> names = new HashSet<>();
        // Legacy return keys cannot represent same-named tables from different datasets.
        for (Resource resource : resources) {
            if (!names.add(resource.getResourceName())) {
                throw new IllegalArgumentException("Duplicate resource names require separate qualified field lookups");
            }
        }
        for (Resource resource : resources) {
            getResourceFields(getQualifiedResourceIdentity(resource))
                    .ifPresent(fields -> result.put(resource.getResourceName(), fields));
        }
        return result;
    }

    /**
     * Helper method to extract fields from a BigQuery table.
     *
     * @param table     The BigQuery table
     * @param tableName The table name (for logging)
     * @return List of fields or null if schema is not available
     */
    private List<Field> extractFieldsFromTable(Table table, String tableName) {
        if (table == null) {
            return null;
        }

        Schema schema = table.getDefinition().getSchema();
        if (schema == null) {
            this.getLogger().warn("Schema not found for table: {}", tableName);
            return new ArrayList<>();
        }

        return schema.getFields().stream()
                .map(field -> {
                    boolean isNullable = field.getMode() == null ||
                            field.getMode().equals(com.google.cloud.bigquery.Field.Mode.NULLABLE);
                    return new Field(
                            field.getName(),
                            standardSQLTypeToDataType(field.getType().getStandardType()),
                            isNullable
                    );
                })
                .collect(Collectors.toList());
    }

    @Override
    public void testConnection() {
        try {
            this.getBigQueryClient().listDatasets().iterateAll();
        } catch (Exception e) {
            throw new RuntimeException("Failed to test connection", e);
        }
    }

    public TableId getTableId() {
        return TableId.of(getResource().getServer().getConnectionDetails().get("project"),
                getResource().getResourceProperties().get("dataset"),
                getResource().getResourceName());
    }

    public Map<String, List<String>> getResourcesDependencies(List<Resource> resources) {
        try {
            Map<String, List<String>> dependencyMappings = new HashMap<>();
            String projectId = this.getConnectionDetails().get("project");

            // Create a map for quick resource lookup by table name
            Map<String, Resource> resourceMap = new HashMap<>();
            for (Resource resource : resources) {
                String tableName = resource.getResourceName();
                String datasetName = resource.getResourceProperties().get("dataset");
                String fullTableName = datasetName + "." + tableName;
                resourceMap.put(fullTableName, resource);
            }

            // Execute the foreign key dependency query
            String dependencyQuery = buildResourceDependencyQuery(projectId);
            QueryJobConfiguration queryConfig = QueryJobConfiguration.newBuilder(dependencyQuery).build();
            TableResult result = this.getBigQueryClient().query(queryConfig);

            // Process the results to build dependency mappings
            for (FieldValueList row : result.iterateAll()) {
                String fkTable = row.get("fk_table").getStringValue();
                String referencedTable = row.get("referenced_table").getStringValue();
                String constraintName = row.get("constraint_name").getStringValue();

                // Find the dataset for these tables
                String fkTableKey = findResourceKey(resourceMap, fkTable);
                String referencedTableKey = findResourceKey(resourceMap, referencedTable);

                if (fkTableKey != null && referencedTableKey != null) {
                    // Get the actual resource objects
                    Resource fkResource = resourceMap.get(fkTableKey);
                    Resource referencedResource = resourceMap.get(referencedTableKey);
                    
                    // Get or create dependency list for the foreign key table using resource name
                    List<String> dependencies = dependencyMappings.computeIfAbsent(fkResource.getResourceName(), k -> new ArrayList<>());

                    // Add the referenced table as a dependency if not already present
                    String referencedResourceName = referencedResource.getResourceName();
                    if (!dependencies.contains(referencedResourceName)) {
                        dependencies.add(referencedResourceName);
                    }
                }
            }

            this.getLogger().info("Found {} resource dependencies", dependencyMappings.size());

            return dependencyMappings;

        } catch (Exception e) {
            this.getLogger().error("Error retrieving resource dependencies", e);
            throw new RuntimeException(e);
        }
    }

    private String buildResourceDependencyQuery(String projectId) {
        // Build the query dynamically to include all datasets in the project
        StringBuilder queryBuilder = new StringBuilder();

        try {
            // Get all datasets in the project
            List<String> datasets = new ArrayList<>();
            for (Dataset dataset : this.getBigQueryClient().listDatasets(projectId).iterateAll()) {
                datasets.add(dataset.getDatasetId().getDataset());
            }

            if (datasets.isEmpty()) {
                return "SELECT NULL as fk_table, NULL as referenced_table, NULL as constraint_name WHERE FALSE";
            }

            // Build UNION query for all datasets
            for (int i = 0; i < datasets.size(); i++) {
                if (i > 0) {
                    queryBuilder.append(" UNION ALL ");
                }

                String datasetName = datasets.get(i);
                String datasetPath = SqlSafety.quoteBigQueryPath(projectId, datasetName);
                queryBuilder.append(String.format("""
                                (
                                WITH fk_constraints AS (
                                  SELECT *
                                  FROM %s.INFORMATION_SCHEMA.TABLE_CONSTRAINTS
                                  WHERE constraint_type = 'FOREIGN KEY'
                                ),
                                fk_cols AS (
                                  SELECT
                                    k.constraint_name,
                                    k.table_name        AS fk_table,
                                    k.column_name       AS fk_column,
                                    k.ordinal_position  AS fk_ordinal,
                                    k.position_in_unique_constraint AS pk_pos
                                  FROM %s.INFORMATION_SCHEMA.KEY_COLUMN_USAGE AS k
                                  JOIN fk_constraints c
                                    ON k.constraint_name = c.constraint_name
                                   AND k.constraint_schema = c.constraint_schema
                                   AND k.table_name = c.table_name
                                ),
                                ref_tables AS (
                                  SELECT
                                    c.constraint_name,
                                    c.table_name AS pk_table
                                  FROM %s.INFORMATION_SCHEMA.CONSTRAINT_COLUMN_USAGE AS c
                                  JOIN fk_constraints fc
                                    ON c.constraint_name = fc.constraint_name
                                   AND c.constraint_schema = fc.constraint_schema
                                  GROUP BY c.constraint_name, c.table_name
                                ),
                                pk_constraints AS (
                                  SELECT table_name AS pk_table, constraint_name AS pk_constraint_name
                                  FROM %s.INFORMATION_SCHEMA.TABLE_CONSTRAINTS
                                  WHERE constraint_type = 'PRIMARY KEY'
                                ),
                                pk_cols AS (
                                  SELECT
                                    k.constraint_name,
                                    k.table_name AS pk_table,
                                    k.column_name AS pk_column,
                                    k.ordinal_position AS pk_ordinal
                                  FROM %s.INFORMATION_SCHEMA.KEY_COLUMN_USAGE AS k
                                  JOIN pk_constraints p
                                    ON k.constraint_name = p.pk_constraint_name
                                   AND k.table_name      = p.pk_table
                                )
                                SELECT
                                  fc.fk_table,
                                  rt.pk_table        AS referenced_table,
                                  fc.constraint_name
                                FROM fk_cols fc
                                JOIN ref_tables rt
                                  USING (constraint_name)
                                JOIN pk_constraints pc
                                  ON pc.pk_table = rt.pk_table
                                JOIN pk_cols pk
                                  ON pk.constraint_name = pc.pk_constraint_name
                                 AND pk.pk_ordinal      = fc.pk_pos
                                )
                                """, datasetPath, datasetPath, datasetPath, datasetPath, datasetPath));
            }

            queryBuilder.append(" ORDER BY fk_table, constraint_name");

        } catch (Exception e) {
            this.getLogger().error("Error building dependency query", e);
            return "SELECT NULL as fk_table, NULL as referenced_table, NULL as constraint_name WHERE FALSE";
        }

        return queryBuilder.toString();
    }

    private String findResourceKey(Map<String, Resource> resourceMap, String tableName) {
        // Try to find the resource key that matches the table name
        for (String key : resourceMap.keySet()) {
            if (key.endsWith("." + tableName)) {
                return key;
            }
        }
        return null;
    }

    /**
     * Gets primary key columns for a specific table
     *
     * @param projectId   The project ID
     * @param datasetName The dataset name
     * @param tableName   The table name
     * @return List of primary key column names in ordinal order
     */
    private List<String> getPrimaryKeyColumnsForTable(String projectId, String datasetName, String tableName) {
        List<String> primaryKeyColumns = new ArrayList<>();

        try {
            String datasetPath = SqlSafety.quoteBigQueryPath(projectId, datasetName);
            String quotedTableName = SqlSafety.quoteSqlLiteral(tableName);
            String primaryKeyQuery = String.format("""
                    SELECT
                        k.column_name,
                        k.ordinal_position
                    FROM %s.INFORMATION_SCHEMA.KEY_COLUMN_USAGE AS k
                    JOIN %s.INFORMATION_SCHEMA.TABLE_CONSTRAINTS AS c
                        ON k.constraint_name = c.constraint_name
                        AND k.constraint_schema = c.constraint_schema
                        AND k.table_name = c.table_name
                    WHERE c.constraint_type = 'PRIMARY KEY'
                        AND k.table_name = %s
                    ORDER BY k.ordinal_position
                    """, datasetPath, datasetPath, quotedTableName);

            QueryJobConfiguration queryConfig = QueryJobConfiguration.newBuilder(primaryKeyQuery).build();
            TableResult result = this.getBigQueryClient().query(queryConfig);

            for (FieldValueList row : result.iterateAll()) {
                String columnName = row.get("column_name").getStringValue();
                primaryKeyColumns.add(columnName);
            }

            if (!primaryKeyColumns.isEmpty()) {
                logger.info("Retrieved {} primary key column(s) for table {}.{}",
                        primaryKeyColumns.size(), datasetName, tableName);
            }

        } catch (Exception e) {
            logger.warn("Failed to query primary key constraints for table {}.{}: {}",
                    datasetName, tableName, e.getMessage());
        }

        return primaryKeyColumns;
    }

    @Override
    public Map<String, Map<String, String>> getPropertiesForMerge(List<Resource> resources) {
        Map<String, Map<String, String>> result = new HashMap<>();
        try {
            String projectId = this.getConnectionDetails().get("project");
            Map<String, List<String>> allPrimaryKeyColumns = getAllPrimaryKeyColumns(projectId);

            for (Resource resource : resources) {
                String resourceName = resource.getResourceName();
                String datasetName = resource.getResourceProperties().get("dataset");
                String tableKey = datasetName + "." + resourceName;
                List<String> primaryKeyColumns = allPrimaryKeyColumns.getOrDefault(tableKey, new ArrayList<>());
                Map<String, String> mergeProperties = new HashMap<>();

                if (!primaryKeyColumns.isEmpty()) {
                    mergeProperties.put(BigQueryWriter.PRIMARY_KEY_COLUMNS, String.join(",", primaryKeyColumns));
                    mergeProperties.put(BigQueryWriter.MERGE, "true");

                } else {
                    mergeProperties.put(BigQueryWriter.MERGE, "false");
                    logger.info("No primary key columns found for table {}, merge disabled", tableKey);
                }

                result.put(resourceName, mergeProperties);
            }

            logger.info("Generated merge properties for {} resources", result.size());

        } catch (Exception e) {
            logger.error("Error occurred while generating merge properties: {}", e.getMessage(), e);
        }

        return result;
    }
}

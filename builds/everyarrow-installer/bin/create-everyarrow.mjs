#!/usr/bin/env node
import { createHash, randomBytes } from "node:crypto";
import { consoleNginxConfig } from "../lib/console-nginx.mjs";
import { installRunnerPackage, MAX_RUNNER_PACKAGE_BYTES } from "../lib/runner-package.mjs";
import { existsSync, readFileSync } from "node:fs";
import fs from "node:fs/promises";
import http from "node:http";
import https from "node:https";
import net from "node:net";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { spawnSync } from "node:child_process";
import readline from "node:readline/promises";
import {
  KEYCLOAK_THEME_NAME,
  copyKeycloakImageContext,
  keycloakComposeServices,
  keycloakRealmThemeScript,
} from "../lib/keycloak-theme.mjs";
import {
  ADVENTUREWORKS_INITDB_SEED_FILE,
  loadAdventureWorksManifest,
  POSTGRES_SEED_FILES,
  copyAdventureWorksSeed,
  copyPostgresSeedSql,
} from "../lib/postgres-seed.mjs";
import {
  PLATFORM_IMAGES,
} from "../lib/platform-images.mjs";
import {
  LOCAL_POSTGRES_IMAGE,
  artemisComposeImageBlock,
  copyRuntimeImageContexts,
  postgresComposeImageBlock,
} from "../lib/runtime-image-contexts.mjs";
import {
  privateIpv4Default,
  privateIpv4Value,
} from "../lib/network-policy.mjs";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const PACKAGE_ROOT = path.resolve(__dirname, "..");
const ADVENTUREWORKS_CONNECTION_MANIFEST = readFileSync(
  path.join(PACKAGE_ROOT, "demo", "adventureworks-connections.json"),
  "utf8",
);
const DEFAULT_EVERYARROW_CONTEXT = path.resolve(PACKAGE_ROOT, "..", "..");

const PRODUCT_PRESETS = {
  platform: {
    label: "EveryArrow Platform",
    cloudPlugins: "security,perch,console,foundry,health",
    awsPlugins: "security,perch,console,foundry,swarm,health",
  },
  dittoe: {
    label: "EveryArrow DITTOE",
    cloudPlugins: "security,perch,console,health",
    awsPlugins: "security,perch,console,swarm,health",
  },
  perch: {
    label: "EveryArrow Perch",
    cloudPlugins: "security,perch,console,health",
    awsPlugins: "security,perch,console,health",
  },
  all: {
    label: "Everything local",
    cloudPlugins: "all",
    awsPlugins: "all",
  },
};

const PLATFORM_CONSOLE_ID = "f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8";
const INSTALLATION_OWNER_PRINCIPAL_ID = "0e0fbb1d-30bd-458e-a808-2bb69cb3e105";
const PLATFORM_CUSTOMER_ID = "0e0fbb1d-30bd-458e-a808-2bb69cb3e102";
const LOCAL_DEMO_SOURCE_DB = "everyarrow_demo_source";
const LOCAL_DEMO_TARGET_DB = "everyarrow_demo_target";
const LOCAL_DEMO_SOURCE_CONNECTION_ID = 900001;
const LOCAL_DEMO_TARGET_CONNECTION_ID = 900002;
const LOCAL_DEMO_S3_CONNECTION_ID = 900003;
const LOCAL_DEMO_BIGQUERY_CONNECTION_ID = 900004;
const DATABASE_ROLES = {
  runtime: "ea_runtime",
  demo: "ea_demo_runtime",
};

const PLUGIN_RELEASES = {
  security: {
    tagPrefix: "security-plugin-v",
    devTagPrefix: "security-plugin-dev-v",
    assetPattern: /^security-plugin-[^/]+\.jar$/,
    runtimeId: "security",
  },
  perch: {
    tagPrefix: "perch-plugin-v",
    devTagPrefix: "perch-plugin-dev-v",
    assetPattern: /^perch-plugin-[^/]+\.jar$/,
    runtimeId: "perch",
  },
  console: {
    tagPrefix: "everyarrow-console-plugin-v",
    devTagPrefix: "everyarrow-console-plugin-dev-v",
    assetPattern: /^everyarrow-console-plugin-[^/]+\.jar$/,
    runtimeId: "console",
  },
  foundry: {
    tagPrefix: "foundry-plugin-v",
    devTagPrefix: "foundry-plugin-dev-v",
    assetPattern: /^foundry-plugin-[^/]+\.jar$/,
    runtimeId: "foundry",
  },
  swarm: {
    tagPrefix: "dittoe-swarm-controller-plugin-v",
    devTagPrefix: "dittoe-swarm-controller-plugin-dev-v",
    assetPattern: /^dittoe-swarm-controller-plugin-[^/]+\.jar$/,
    runtimeId: "swarm",
  },
  health: {
    tagPrefix: "plugin-health-monitor-v",
    devTagPrefix: "plugin-health-monitor-dev-v",
    assetPattern: /^plugin-health-monitor-[^/]+\.jar$/,
    runtimeId: "health",
  },
};

const PLUGIN_ALIASES = {
  "security-plugin": "security",
  "perch-plugin": "perch",
  "everyarrow-console-plugin": "console",
  "foundry-plugin": "foundry",
  "dittoe-swarm-controller-plugin": "swarm",
  "plugin-health-monitor": "health",
};

const ALL_BUILT_PLUGIN_IDS = [
  "security",
  "perch",
  "console",
  "foundry",
  "swarm",
  "health",
];

const DEFAULTS = {
  projectName: "everyarrow-docker",
  mode: "local",
  product: "platform",
  enableMfa: false,
  adminEmail: "admin@local.everyarrow.test",
  adminPassword: "",
  consolePort: 3000,
  eventManagerPort: 18090,
  postgresPort: 15432,
  keycloakPort: 18081,
  workspaceDir: "everyarrow-workspace",
  platformApiKey: "",
  dbName: "EveryArrow",
  dbUser: "ea_admin",
  keycloakRealm: "everyarrow",
  keycloakClientId: "everyarrow-console",
  keycloakAdminUser: "admin",
  keycloakAdminPassword: "",
  awsRegion: "us-east-1",
  awsAccessKeyId: "",
  awsSecretAccessKey: "",
  awsSessionToken: "",
  awsCredentialExpiration: "",
  cloudBackendUri: "https://dev.backend.everyarrow.io",
  cloudKeycloakUrl: "https://keycloak.everyarrow.io/",
  cloudKeycloakRealm: "uiconsole-dev",
  cloudKeycloakClientId: "everyarrow-app",
  cloudQueryPath: "/ea-console/query",
  cloudEventPath: "/ea-console/event",
  cloudSocketPath: "/socket.io/",
  swarmEc2InstanceType: "t3.small",
  swarmEc2VolumeSize: 8,
  swarmRunnerQueue: "swarm.runner.commands",
  dockerRunnerId: "everyarrow-docker-runner",
  dockerRunnerMemoryMb: 768,
  dockerRunnerReservedMemoryMb: 3072,
  dockerRunnerPoolMax: 16,
  swarmMaxConcurrentRunners: 3,
  efsMountPath: "/mnt/efs",
  releaseChannel: "dev",
  productReleaseRepository: "EveryArrow/everyarrow",
};

main().catch((error) => {
  console.error(`\nEveryArrow installer failed: ${error.message}`);
  if (process.env.EVERYARROW_DEBUG) {
    console.error(error.stack);
  }
  process.exit(1);
});

async function main() {
  const { command, positionals, flags } = parseArgs(process.argv.slice(2));

  switch (command) {
    case "init":
      await initCommand(positionals[0], flags);
      return;
    case "doctor":
      await doctorCommand(positionals[0] ?? ".", flags);
      return;
    case "up":
    case "down":
    case "logs":
      await composeCommand(command, positionals[0] ?? ".", flags);
      return;
    case "help":
    default:
      printHelp();
  }
}

function parseArgs(args) {
  let command = "init";
  const positionals = [];
  const flags = {};

  if (args[0] && !args[0].startsWith("-")) {
    command = args.shift();
  }

  for (let i = 0; i < args.length; i += 1) {
    const arg = args[i];
    if (!arg.startsWith("-")) {
      positionals.push(arg);
      continue;
    }

    const [rawKey, inlineValue] = arg.replace(/^--/, "").split("=", 2);
    const key = rawKey.replace(/-([a-z])/g, (_, letter) => letter.toUpperCase());
    if ([
      "yes",
      "force",
      "dry-run",
      "configuration-only",
      "help",
      "skip-aws-validate",
      "skip-aws-credential-export",
      "enable-mfa",
      "disable-mfa",
      "fresh",
      "refresh-artifacts",
      "detach",
      "no-follow",
    ].includes(rawKey)) {
      flags[key] = true;
      continue;
    }

    const next = inlineValue ?? args[++i];
    if (next === undefined) {
      throw new Error(`Missing value for ${arg}`);
    }
    flags[key] = next;
  }

  if (flags.help) {
    command = "help";
  }

  return { command, positionals, flags };
}

function findEventManagerContext(everyarrowContext) {
  return path.join(everyarrowContext, "event-manager");
}

function findDittoeEngineContext(everyarrowContext) {
  return path.join(everyarrowContext, "dittoe-engine");
}

async function initCommand(targetArg, flags) {
  const interactive = !flags.yes && process.stdin.isTTY;
  const rl = interactive ? readline.createInterface({ input: process.stdin, output: process.stdout }) : null;
  try {
    const answers = await collectAnswers(targetArg, flags, rl);
    if (flags.configurationOnly && answers.mode !== "local") {
      throw new Error("--configuration-only requires local mode for a source build.");
    }
    const targetDir = path.resolve(process.cwd(), targetArg ?? answers.projectFolder);
    await ensureTarget(targetDir, flags.force);
    await writeProject(targetDir, answers, Boolean(flags.dryRun), Boolean(flags.configurationOnly));

    if (flags.dryRun) {
      console.log(`Dry run OK. Would create ${targetDir}`);
      return;
    }

    if (flags.configurationOnly) {
      console.log(`Source-build configuration created at ${targetDir}; artifacts must be built before startup.`);
    } else {
      printSuccess(targetDir, answers);
    }
  } finally {
    rl?.close();
  }
}

async function collectAnswers(targetArg, flags, rl) {
  const requestedProject = await ask(rl, "Project folder", flags.projectName ?? targetArg ?? DEFAULTS.projectName);
  const projectName = path.basename(path.resolve(requestedProject));
  const mode = normalizeMode(flags.mode ?? DEFAULTS.mode);
  const product = normalizeChoice(
    flags.product ?? DEFAULTS.product,
    Object.keys(PRODUCT_PRESETS),
  );
  const enableMfa = flags.disableMfa
    ? false
    : flags.enableMfa
      ? true
      : booleanValue(
          process.env.EVERYARROW_ENABLE_MFA ?? DEFAULTS.enableMfa,
          "MFA setting",
        );
  const releaseChannel = normalizeChoice(
    await ask(
      rl,
      "Artifact release channel: dev or prod",
      flags.releaseChannel ?? process.env.EVERYARROW_RELEASE_CHANNEL ?? DEFAULTS.releaseChannel,
    ),
    ["dev", "prod"],
  );
  const sharedGithubToken = flags.githubToken
    ?? process.env.EVERYARROW_GITHUB_TOKEN
    ?? process.env.GH_TOKEN
    ?? "";
  const everyarrowContext = path.resolve(
    flags.everyarrowContext
      ?? process.env.EVERYARROW_SOURCE_ROOT
      ?? DEFAULT_EVERYARROW_CONTEXT,
  );
  const productGithubToken = sharedGithubToken;

  const answers = {
    projectName,
    projectFolder: requestedProject,
    mode,
    product,
    productLabel: PRODUCT_PRESETS[product].label,
    enableMfa,
    plugins: flags.plugins ?? defaultPluginSpec(product, mode),
    swarmRunnerProvider: (flags.swarmRunnerProvider ?? (mode === "aws" ? "EC2" : "DOCKER")).trim().toUpperCase(),
    dockerRunnerId: flags.dockerRunnerId ?? DEFAULTS.dockerRunnerId,
    dockerRunnerMemoryMb: numberValue(flags.dockerRunnerMemoryMb ?? DEFAULTS.dockerRunnerMemoryMb, "Docker runner memory"),
    dockerRunnerReservedMemoryMb: numberValue(flags.dockerRunnerReservedMemoryMb ?? DEFAULTS.dockerRunnerReservedMemoryMb, "Docker runner reserved memory"),
    dockerRunnerPoolMax: numberValue(flags.dockerRunnerPoolMax ?? DEFAULTS.dockerRunnerPoolMax, "Docker runner pool maximum"),
    hostUid: flags.hostUid ?? (typeof process.getuid === "function" ? process.getuid() : 1000),
    hostGid: flags.hostGid ?? (typeof process.getgid === "function" ? process.getgid() : 1000),
    adminEmail: await ask(rl, "Installation owner email", flags.adminEmail ?? DEFAULTS.adminEmail),
    adminPassword: await ask(
      rl,
      "Installation owner temporary password",
      flags.adminPassword
        ?? process.env.EVERYARROW_OWNER_PASSWORD
        ?? process.env.EVERYARROW_ADMIN_PASSWORD
        ?? randomBytes(32).toString("base64url"),
      { secret: true },
    ),
    platformApiKey: "",
    consolePort: numberValue(await ask(rl, "Console port", flags.consolePort ?? DEFAULTS.consolePort), "console port"),
    eventManagerPort: numberValue(await ask(rl, "Event Manager port", flags.eventManagerPort ?? DEFAULTS.eventManagerPort), "Event Manager port"),
    postgresPort: numberValue(await ask(rl, "Postgres port", flags.postgresPort ?? DEFAULTS.postgresPort), "Postgres port"),
    keycloakPort: numberValue(await ask(rl, "Keycloak port", flags.keycloakPort ?? DEFAULTS.keycloakPort), "Keycloak port"),
    workspaceDir: await ask(rl, "Host file workspace", flags.workspaceDir ?? DEFAULTS.workspaceDir),
    dbName: flags.dbName ?? DEFAULTS.dbName,
    dbUser: flags.dbUser ?? process.env.POSTGRES_USER ?? DEFAULTS.dbUser,
    dbPassword:
      flags.dbPassword
      ?? process.env.POSTGRES_PASSWORD
      ?? randomBytes(32).toString("base64url"),
    dbRuntimeUser: DATABASE_ROLES.runtime,
    dbRuntimePassword:
      flags.dbRuntimePassword
      ?? process.env.EVERYARROW_DB_RUNTIME_PASSWORD
      ?? randomBytes(32).toString("base64url"),
    dbDemoUser: DATABASE_ROLES.demo,
    dbDemoPassword:
      flags.dbDemoPassword
      ?? process.env.EVERYARROW_DB_DEMO_PASSWORD
      ?? randomBytes(32).toString("base64url"),
    keycloakRealm:
      flags.keycloakRealm
      ?? (mode === "cloud" ? DEFAULTS.cloudKeycloakRealm : DEFAULTS.keycloakRealm),
    keycloakClientId:
      flags.keycloakClientId
      ?? (mode === "cloud" ? DEFAULTS.cloudKeycloakClientId : DEFAULTS.keycloakClientId),
    keycloakAdminUser:
      flags.keycloakAdminUser
      ?? process.env.KEYCLOAK_ADMIN
      ?? DEFAULTS.keycloakAdminUser,
    keycloakAdminPassword:
      flags.keycloakAdminPassword
      ?? process.env.KEYCLOAK_ADMIN_PASSWORD
      ?? randomBytes(32).toString("base64url"),
    keycloakDbPassword:
      flags.keycloakDbPassword
      ?? process.env.KEYCLOAK_DB_PASSWORD
      ?? randomBytes(32).toString("base64url"),
    artemisUser: flags.artemisUser ?? process.env.EVERYARROW_ARTEMIS_USER ?? "everyarrow_broker",
    artemisPassword:
      flags.artemisPassword
      ?? process.env.EVERYARROW_ARTEMIS_PASSWORD
      ?? randomBytes(32).toString("base64url"),
    seedSqlDir: flags.seedSqlDir ?? process.env.EVERYARROW_SEED_SQL_DIR ?? "",
    eventManagerContext: flags.eventManagerContext
      ?? process.env.EVERYARROW_EVENT_MANAGER_CONTEXT
      ?? findEventManagerContext(everyarrowContext),
    dittoeEngineContext: flags.dittoeEngineContext
      ?? process.env.EVERYARROW_DITTOE_ENGINE_CONTEXT
      ?? findDittoeEngineContext(everyarrowContext),
    everyarrowContext,
    pluginJarSource: flags.pluginJarSource ?? "./docker/plugin-jars",
    releaseChannel,
    productGithubToken,
    productReleaseRepository:
      flags.productReleaseRepository
      ?? process.env.EVERYARROW_RELEASE_REPOSITORY
      ?? DEFAULTS.productReleaseRepository,
    consoleReleaseTag:
      flags.consoleReleaseTag
      ?? process.env.EVERYARROW_CONSOLE_RELEASE_TAG
      ?? "",
    dittoeRunnerReleaseTag:
      flags.dittoeRunnerReleaseTag
      ?? process.env.EVERYARROW_DITTOE_RUNNER_RELEASE_TAG
      ?? "",
    cloudBackendUri: flags.cloudBackendUri ?? process.env.EVERYARROW_CLOUD_BACKEND_URI ?? DEFAULTS.cloudBackendUri,
    cloudKeycloakUrl:
      flags.cloudKeycloakUrl
      ?? process.env.EVERYARROW_CLOUD_KEYCLOAK_URL
      ?? DEFAULTS.cloudKeycloakUrl,
    cloudQueryPath: flags.cloudQueryPath ?? DEFAULTS.cloudQueryPath,
    cloudEventPath: flags.cloudEventPath ?? DEFAULTS.cloudEventPath,
    cloudSocketPath: flags.cloudSocketPath ?? DEFAULTS.cloudSocketPath,
    serviceApiKey: flags.serviceApiKey ?? `ea_svc_${randomBytes(24).toString("base64url")}`,
    adminApiKey: flags.adminApiKey ?? `ea_user_${randomBytes(24).toString("base64url")}`,
    connectionEncryptionKey: randomBytes(32).toString("base64"),
    registrationClaimSecret:
      flags.registrationClaimSecret
      ?? process.env.EVERYARROW_REGISTRATION_CLAIM_SECRET
      ?? randomBytes(32).toString("base64url"),
    awsProfile:
      flags.awsProfile
      ?? process.env.EA_DEMO_AWS_PROFILE
      ?? process.env.AWS_PROFILE
      ?? "",
    awsRegion:
      flags.awsRegion
      ?? process.env.EA_CONNECTION_AWS_REGION
      ?? process.env.AWS_REGION
      ?? DEFAULTS.awsRegion,
    awsAccessKeyId: flags.awsAccessKeyId ?? process.env.AWS_ACCESS_KEY_ID ?? DEFAULTS.awsAccessKeyId,
    awsSecretAccessKey: flags.awsSecretAccessKey ?? process.env.AWS_SECRET_ACCESS_KEY ?? DEFAULTS.awsSecretAccessKey,
    awsSessionToken: flags.awsSessionToken ?? process.env.AWS_SESSION_TOKEN ?? DEFAULTS.awsSessionToken,
    awsCredentialExpiration: flags.awsCredentialExpiration ?? DEFAULTS.awsCredentialExpiration,
    awsS3Bucket: "",
    demoS3Bucket:
      flags.demoS3Bucket
      ?? process.env.EA_CONNECTION_DEMO_S3_BUCKET
      ?? "",
    demoS3Prefix:
      flags.demoS3Prefix
      ?? process.env.EA_CONNECTION_DEMO_S3_PREFIX
      ?? "everyarrow-demo/0-6-1/local-run/",
    demoBigQueryProject:
      flags.demoBigqueryProject
      ?? process.env.EA_CONNECTION_BIGQUERY_PROJECT
      ?? "",
    demoBigQueryDataset:
      flags.demoBigqueryDataset
      ?? process.env.EA_CONNECTION_BIGQUERY_DATASET
      ?? "everyarrow_demo_0_6_1",
    demoBigQueryServiceAccountKey:
      flags.demoBigqueryServiceAccountKey
      ?? process.env.EA_CONNECTION_BIGQUERY_SERVICE_ACCOUNT_KEY
      ?? "",
    demoBigQueryServiceAccountKeyFile:
      flags.demoBigqueryServiceAccountKeyFile
      ?? process.env.EA_DEMO_BIGQUERY_SERVICE_ACCOUNT_KEY_FILE
      ?? "",
    swarmAmqHost: "",
    swarmAmqBindAddress: "",
    swarmEc2AmiId: "",
    swarmEc2InstanceType: flags.swarmEc2InstanceType ?? DEFAULTS.swarmEc2InstanceType,
    swarmEc2SecurityGroup: "",
    swarmEc2IamRole: "",
    swarmEc2KeyName: "",
    swarmEc2SubnetId: "",
    swarmEc2VolumeSize: numberValue(flags.swarmEc2VolumeSize ?? DEFAULTS.swarmEc2VolumeSize, "EC2 volume size"),
    swarmRunnerQueue: flags.swarmRunnerQueue ?? DEFAULTS.swarmRunnerQueue,
    efsMountPath: flags.efsMountPath ?? DEFAULTS.efsMountPath,
    efsFileSystemId: "",
    efsAccessPointId: "",
  };

  answers.serviceApiKeyHash = sha256(answers.serviceApiKey);
  answers.adminApiKeyHash = sha256(answers.adminApiKey);
  answers.adminSubject = INSTALLATION_OWNER_PRINCIPAL_ID;
  if (!new Set(["DOCKER", "EC2"]).has(answers.swarmRunnerProvider)) {
    throw new Error("--swarm-runner-provider must be DOCKER or EC2");
  }
  // A local or BYO-AWS control plane may execute different runs through either
  // configured adapter. The selected provider is only the installation default;
  // it must not remove the Docker pool when EC2 is also configured.
  answers.dockerRunner = mode !== "cloud";
  answers.dockerRunnerPoolSize = answers.dockerRunner
    ? numberValue(flags.dockerRunnerPoolSize ?? dockerRunnerPoolSize(answers), "Docker runner pool size")
    : 0;
  answers.swarmMaxConcurrentRunners = numberValue(
    flags.swarmMaxConcurrentRunners
      ?? (answers.dockerRunner ? answers.dockerRunnerPoolSize : DEFAULTS.swarmMaxConcurrentRunners),
    "Swarm maximum concurrent runners",
  );
  if (answers.dockerRunner && answers.swarmMaxConcurrentRunners > answers.dockerRunnerPoolSize) {
    throw new Error("--swarm-max-concurrent-runners cannot exceed --docker-runner-pool-size for DOCKER runners");
  }
  if (answers.dockerRunner) {
    answers.plugins = ensurePlugin(answers.plugins, "swarm");
    answers.efsMountPath = "/workspace/runner-artifacts";
  }

  if (mode === "cloud") {
    answers.platformApiKey =
      flags.platformApiKey ?? process.env.EVERYARROW_PLATFORM_API_KEY ?? "";
    answers.cloudBackendUri = await ask(rl, "EveryArrow cloud backend URL", answers.cloudBackendUri);
    answers.cloudKeycloakUrl = await ask(
      rl,
      "EveryArrow hosted Keycloak URL",
      answers.cloudKeycloakUrl,
    );
    answers.keycloakRealm = await ask(rl, "EveryArrow hosted Keycloak realm", answers.keycloakRealm);
    answers.keycloakClientId = await ask(
      rl,
      "EveryArrow hosted Keycloak client ID",
      answers.keycloakClientId,
    );
  } else if (mode === "aws") {
    answers.awsProfile = await ask(rl, "AWS profile", flags.awsProfile ?? process.env.AWS_PROFILE ?? "default");
    answers.awsRegion = await ask(rl, "AWS region", flags.awsRegion ?? process.env.AWS_REGION ?? DEFAULTS.awsRegion);
    answers.awsS3Bucket = await ask(rl, "Optional S3 data bucket", flags.awsS3Bucket ?? "");
    answers.swarmAmqHost = await ask(rl, "Runner-reachable Docker host private IP/DNS for Artemis", flags.swarmAmqHost ?? process.env.SWARM_AMQ_HOST ?? "");
    answers.swarmAmqBindAddress = privateIpv4Value(
      await ask(
        rl,
        "Docker host private IPv4 address for Artemis",
        flags.swarmAmqBindAddress
          ?? process.env.SWARM_AMQ_BIND_ADDRESS
          ?? privateIpv4Default(answers.swarmAmqHost),
      ),
      "Artemis private bind address",
    );
    answers.swarmEc2AmiId = await ask(rl, "Runner AMI ID", flags.swarmEc2AmiId ?? process.env.SWARM_EC2_AMI_ID ?? "");
    answers.swarmEc2SecurityGroup = await ask(rl, "Runner security group ID", flags.swarmEc2SecurityGroup ?? process.env.SWARM_EC2_SECURITY_GROUP ?? "");
    answers.swarmEc2IamRole = await ask(rl, "Runner IAM instance profile", flags.swarmEc2IamRole ?? process.env.SWARM_EC2_IAM_ROLE ?? "");
    answers.swarmEc2KeyName = await ask(rl, "Optional EC2 key pair name", flags.swarmEc2KeyName ?? process.env.SWARM_EC2_KEY_NAME ?? "");
    answers.swarmEc2SubnetId = await ask(rl, "Optional runner subnet ID", flags.swarmEc2SubnetId ?? process.env.SWARM_EC2_SUBNET_ID ?? "");
    answers.efsFileSystemId = await ask(rl, "EFS file system ID", flags.efsFileSystemId ?? process.env.EFS_FILE_SYSTEM_ID ?? "");
    answers.efsAccessPointId = await ask(rl, "EFS access point ID", flags.efsAccessPointId ?? process.env.EFS_ACCESS_POINT_ID ?? "");
    if (!flags.skipAwsValidate) {
      validateAws(answers.awsProfile);
    }
    if (!flags.skipAwsCredentialExport && !answers.awsAccessKeyId) {
      Object.assign(answers, exportAwsCredentials(answers.awsProfile));
    }
  }

  if (mode === "local" && answers.awsProfile) {
    if (!flags.skipAwsValidate) {
      validateAws(answers.awsProfile);
    }
    if (!flags.skipAwsCredentialExport && !answers.awsAccessKeyId) {
      Object.assign(answers, exportAwsCredentials(answers.awsProfile));
    }
  }

  if (
    answers.demoBigQueryServiceAccountKey
    && answers.demoBigQueryServiceAccountKeyFile
  ) {
    throw new Error(
      "Set only one of --demo-bigquery-service-account-key or --demo-bigquery-service-account-key-file.",
    );
  }
  if (answers.demoBigQueryServiceAccountKeyFile) {
    answers.demoBigQueryServiceAccountKey = await encodeBigQueryServiceAccountKey(
      answers.demoBigQueryServiceAccountKeyFile,
    );
  }

  return answers;
}

async function ask(rl, label, defaultValue, options = {}) {
  if (!rl) {
    return String(defaultValue ?? "");
  }
  const suffix = defaultValue ? ` (${options.secret ? "hidden default" : defaultValue})` : "";
  const answer = await rl.question(`${label}${suffix}: `);
  return answer.trim() || String(defaultValue ?? "");
}

function normalizeChoice(value, choices) {
  const normalized = String(value).trim().toLowerCase();
  if (!choices.includes(normalized)) {
    throw new Error(`Expected one of ${choices.join(", ")}, got '${value}'`);
  }
  return normalized;
}

function normalizeMode(value) {
  const aliases = {
    local: "local",
    everyarrow: "cloud",
    "everyarrow-cloud": "cloud",
    platform: "cloud",
    cloud: "cloud",
    aws: "aws",
    "own-aws": "aws",
    byoa: "aws",
  };
  const normalized = aliases[String(value).trim().toLowerCase()];
  if (!normalized) {
    throw new Error(`Expected cloud, local, or aws, got '${value}'`);
  }
  return normalized;
}

function defaultPluginSpec(product, mode) {
  const preset = PRODUCT_PRESETS[product] ?? PRODUCT_PRESETS.platform;
  return mode === "aws" ? preset.awsPlugins : preset.cloudPlugins;
}

function ensurePlugin(pluginSpec, plugin) {
  if (pluginSpec === "all") {
    return pluginSpec;
  }
  const plugins = pluginSpec.split(",").map((value) => value.trim()).filter(Boolean);
  return plugins.includes(plugin) ? plugins.join(",") : [...plugins, plugin].join(",");
}

function numberValue(value, label) {
  const parsed = Number.parseInt(String(value), 10);
  if (!Number.isFinite(parsed) || parsed <= 0) {
    throw new Error(`Invalid ${label}: ${value}`);
  }
  return parsed;
}

function booleanValue(value, label) {
  const normalized = String(value).trim().toLowerCase();
  if (["true", "yes", "y", "1"].includes(normalized)) {
    return true;
  }
  if (["false", "no", "n", "0"].includes(normalized)) {
    return false;
  }
  throw new Error(`Invalid ${label}: ${value}`);
}

function validateAws(profile) {
  const result = spawnSync("aws", ["sts", "get-caller-identity", "--profile", profile], {
    encoding: "utf8",
    stdio: "pipe",
  });
  if (result.status !== 0) {
    throw new Error(`AWS profile '${profile}' did not validate. Run 'aws sso login --profile ${profile}' and retry.`);
  }
}

function exportAwsCredentials(profile) {
  const result = spawnSync("aws", ["configure", "export-credentials", "--profile", profile, "--format", "env"], {
    encoding: "utf8",
    stdio: "pipe",
  });
  if (result.status !== 0) {
    throw new Error(`AWS credentials for profile '${profile}' could not be exported. Run 'aws sso login --profile ${profile}' and retry.`);
  }
  return parseExportedAwsEnv(result.stdout);
}

async function encodeBigQueryServiceAccountKey(filePath) {
  const resolvedPath = path.resolve(filePath);
  const contents = await fs.readFile(resolvedPath, "utf8");
  let parsed;
  try {
    parsed = JSON.parse(contents);
  } catch {
    throw new Error("The BigQuery service-account key file is not valid JSON.");
  }
  if (
    parsed?.type !== "service_account"
    || typeof parsed.private_key !== "string"
    || typeof parsed.client_email !== "string"
  ) {
    throw new Error("The BigQuery credential file is not a service-account key.");
  }
  return Buffer.from(contents, "utf8").toString("base64");
}

function parseExportedAwsEnv(output) {
  const values = {};
  for (const line of output.split(/\r?\n/)) {
    const match = line.match(/^export\s+([A-Z0-9_]+)=(.*)$/);
    if (!match) {
      continue;
    }
    const [, key, rawValue] = match;
    values[key] = rawValue.replace(/^['"]|['"]$/g, "");
  }

  if (!values.AWS_ACCESS_KEY_ID || !values.AWS_SECRET_ACCESS_KEY) {
    throw new Error("AWS credential export did not include an access key and secret key.");
  }

  return {
    awsAccessKeyId: values.AWS_ACCESS_KEY_ID,
    awsSecretAccessKey: values.AWS_SECRET_ACCESS_KEY,
    awsSessionToken: values.AWS_SESSION_TOKEN ?? "",
    awsCredentialExpiration: values.AWS_CREDENTIAL_EXPIRATION ?? "",
  };
}

async function ensureTarget(targetDir, force) {
  if (!existsSync(targetDir)) {
    return;
  }
  const entries = await fs.readdir(targetDir);
  if (entries.length > 0 && !force) {
    throw new Error(`Target folder is not empty: ${targetDir}. Pass --force to write into it.`);
  }
}

async function writeProject(targetDir, answers, dryRun, configurationOnly = false) {
  const files = renderProjectFiles(answers);
  if (dryRun) {
    for (const file of files) {
      console.log(`would write ${path.join(targetDir, file.path)}`);
    }
    if (answers.mode !== "cloud") {
      console.log(`would copy the '${KEYCLOAK_THEME_NAME}' Keycloak image context`);
    }
    if (configurationOnly) return;
    console.log(`would download Console release from ${answers.productReleaseRepository}`);
    if (answers.mode !== "cloud") {
      console.log(`would download plugin releases from ${answers.productReleaseRepository}`);
    }
    return;
  }

  const artifactManifest = {
    schemaVersion: 1,
    releaseChannel: answers.releaseChannel,
    generatedAt: new Date().toISOString(),
    artifacts: [],
  };

  await fs.mkdir(targetDir, { recursive: true });
  const workspacePaths = [
    answers.workspaceDir,
    path.join(answers.workspaceDir, "data"),
    path.join(answers.workspaceDir, "pmd"),
    path.join(answers.workspaceDir, "exports"),
    path.join(answers.workspaceDir, "runner-artifacts"),
    path.join(answers.workspaceDir, ".runner"),
    path.join(answers.workspaceDir, ".tmp"),
  ];
  for (const workspacePath of workspacePaths) {
    const absolutePath = path.join(targetDir, workspacePath);
    await fs.mkdir(absolutePath, { recursive: true });
    await fs.chmod(absolutePath, 0o775);
  }
  await fs.mkdir(path.join(targetDir, "docker", "console"), { recursive: true });
  if (answers.mode !== "cloud") {
    await fs.mkdir(path.join(targetDir, "docker", "initdb"), { recursive: true });
    await fs.mkdir(path.join(targetDir, "docker", "keycloak"), { recursive: true });
    await fs.mkdir(path.join(targetDir, "docker", "keycloak", "runtime"), { recursive: true });
    await fs.mkdir(path.join(targetDir, "docker", "plugin-jars"), { recursive: true });
    await fs.mkdir(path.join(targetDir, "docker", "config"), { recursive: true });
    if (answers.dockerRunner) {
      await fs.mkdir(path.join(targetDir, "docker", "runner"), { recursive: true });
    }
  }

  for (const file of files) {
    const fullPath = path.join(targetDir, file.path);
    await fs.mkdir(path.dirname(fullPath), { recursive: true });
    await fs.writeFile(fullPath, file.content, file.mode ? { mode: file.mode } : undefined);
    if (file.mode) {
      await fs.chmod(fullPath, file.mode);
    }
  }

  if (answers.mode !== "cloud") {
    await copyRuntimeImageContexts(targetDir);
    await copyKeycloakImageContext(targetDir);
  }

  // Source builds stage their own verified artifacts and database seeds.
  if (configurationOnly) return;
  await downloadConsoleBundle(targetDir, answers, artifactManifest);

  if (answers.mode !== "cloud") {
    await copyPostgresSeedSql({
      targetDir,
      sourceCandidates: [
        answers.seedSqlDir,
        path.join(PACKAGE_ROOT, "seed-sql"),
        process.cwd(),
        path.resolve(process.cwd(), ".."),
        answers.everyarrowContext,
      ],
    });
    await copyAdventureWorksSeed({ targetDir });
    await downloadPluginJars(targetDir, answers, artifactManifest);
    if (answers.dockerRunner) {
      await copyLocalRunnerArtifacts(targetDir, answers, artifactManifest);
    }
  }

  await fs.writeFile(
    path.join(targetDir, "docker", "artifact-manifest.json"),
    `${JSON.stringify(artifactManifest, null, 2)}\n`,
  );
  console.log(
    `[artifacts] Complete: ${artifactManifest.artifacts.length} artifacts recorded in docker/artifact-manifest.json`,
  );
}

function renderProjectFiles(a) {
  const files = [
    { path: ".env", content: envFile(a, false), mode: 0o600 },
    { path: ".env.example", content: envFile(a, true) },
    { path: ".gitignore", content: generatedGitignore() },
    { path: "docker-compose.yml", content: composeFile(a) },
    { path: "README.md", content: readmeFile(a) },
    {
      path: "demo/adventureworks-connections.json",
      content: ADVENTUREWORKS_CONNECTION_MANIFEST,
    },
    { path: "docker/console/config.js", content: consoleRuntimeConfig(a) },
    { path: "docker/console/default.conf", content: consoleNginxConfig(a) },
    { path: `${a.workspaceDir}/README.md`, content: workspaceReadme() },
  ];

  if (a.mode === "cloud") {
    return [
      ...files,
      { path: "docker/cloud-proxy/api-key-proxy.mjs", content: cloudApiKeyProxyScript(a) },
    ];
  }

  return [
    ...files,
    {
      path: "docker/initdb/00-everyarrow-local-settings.sql",
      content: bootstrapSettingsSql(a),
      mode: 0o644,
    },
    { path: "docker/initdb/90-everyarrow-local-demo-databases.sh", content: localDemoDatabasesScript(a), mode: 0o755 },
    { path: "docker/initdb/98-everyarrow-local-perch-environment.sql", content: localPerchEnvironmentSql() },
    {
      path: "docker/initdb/99-everyarrow-local-api-key.sql",
      content: localApiKeySql(a),
      mode: 0o644,
    },
    { path: "docker/initdb/README.md", content: seedReadme() },
    { path: "docker/database/bootstrap-access.sh", content: databaseAccessBootstrapScript(), mode: 0o755 },
    { path: "docker/keycloak/bootstrap-keycloak.sh", content: keycloakBootstrapScript(a), mode: 0o755 },
    { path: "docker/keycloak/sync-identity.sh", content: keycloakIdentitySyncScript(), mode: 0o755 },
    { path: "docker/keycloak/runtime/.gitkeep", content: "" },
    { path: "docker/config/ea.env", content: eventManagerEnv(a), mode: 0o640 },
    ...(a.dockerRunner ? [
      { path: "docker/runner/dittoe-runner.json", content: dockerRunnerConfig(a), mode: 0o600 },
    ] : []),
  ];
}

function generatedGitignore() {
  return `.env
docker/config/ea.env
docker/console/console.tar.gz
docker/plugin-jars/**/*.jar
docker/runner/*.jar
docker/runner/dittoe-runner.json
`;
}

async function downloadConsoleBundle(targetDir, answers, artifactManifest) {
  console.log(
    `[artifacts] Resolving latest ${answers.releaseChannel} Console release from ${answers.productReleaseRepository}...`,
  );
  const release = await resolveGithubRelease({
    repository: answers.productReleaseRepository,
    token: answers.productGithubToken,
    exactTag: answers.consoleReleaseTag,
    tagPrefix: answers.releaseChannel === "dev" ? "console-dev-v" : "console-prod-v",
  });
  console.log(`[artifacts] Selected Console release ${release.tag_name}`);
  const artifact = await downloadVerifiedReleaseAsset({
    repository: answers.productReleaseRepository,
    release,
    token: answers.productGithubToken,
    assetPattern: /^everyarrow-console-(dev|prod)-[^/]+\.tar\.gz$/,
  });
  const destination = path.join(targetDir, "docker", "console", "console.tar.gz");
  await fs.writeFile(destination, artifact.bytes);
  artifactManifest.artifacts.push({
    component: "console",
    repository: answers.productReleaseRepository,
    releaseTag: release.tag_name,
    asset: artifact.name,
    destination: "docker/console/console.tar.gz",
    sha256: artifact.sha256,
  });
}

async function downloadPluginJars(targetDir, answers, artifactManifest) {
  const pluginSpec = answers.plugins === "all" ? ALL_BUILT_PLUGIN_IDS : answers.plugins.split(",");
  const copiedPluginIds = new Set();
  const integrityManifest = {
    schemaVersion: 1,
    algorithm: "SHA-256",
    jars: {},
  };

  for (const rawPlugin of pluginSpec) {
    const plugin = rawPlugin.trim();
    if (!plugin) {
      continue;
    }
    const canonicalPlugin = PLUGIN_ALIASES[plugin] ?? plugin;
    const definition = PLUGIN_RELEASES[canonicalPlugin];
    if (!definition) {
      throw new Error(`No product release mapping is configured for plugin '${plugin}'.`);
    }
    const pluginId = definition.runtimeId;
    if (copiedPluginIds.has(pluginId)) {
      continue;
    }

    console.log(
      `[artifacts] Resolving latest ${answers.releaseChannel} ${pluginId} plugin release from ${answers.productReleaseRepository}...`,
    );
    const release = await resolveGithubRelease({
      repository: answers.productReleaseRepository,
      token: answers.productGithubToken,
      tagPrefix: answers.releaseChannel === "dev"
        ? definition.devTagPrefix
        : definition.tagPrefix,
    });
    console.log(`[artifacts] Selected ${pluginId} plugin release ${release.tag_name}`);
    const artifact = await downloadVerifiedReleaseAsset({
      repository: answers.productReleaseRepository,
      release,
      token: answers.productGithubToken,
      assetPattern: definition.assetPattern,
    });
    const targetDirForPlugin = path.join(targetDir, "docker", "plugin-jars", pluginId);
    // Event Manager resolves EA_PLUGINS entries by filename prefix. Preserve the
    // release asset name in the manifest, but stage it with the runtime id first.
    const stagedName = artifact.name.startsWith(`${pluginId}-`)
      ? artifact.name
      : `${pluginId}-${artifact.name}`;
    await fs.mkdir(targetDirForPlugin, { recursive: true });
    await fs.writeFile(path.join(targetDirForPlugin, stagedName), artifact.bytes);
    integrityManifest.jars[`${pluginId}/${stagedName}`] = artifact.sha256;
    artifactManifest.artifacts.push({
      component: `plugin:${pluginId}`,
      repository: answers.productReleaseRepository,
      releaseTag: release.tag_name,
      asset: artifact.name,
      destination: `docker/plugin-jars/${pluginId}/${stagedName}`,
      sha256: artifact.sha256,
    });
    copiedPluginIds.add(pluginId);
  }

  await fs.writeFile(
    path.join(targetDir, "docker", "plugin-jars", "plugin-integrity.json"),
    `${JSON.stringify(integrityManifest, null, 2)}\n`,
  );
}

async function copyLocalRunnerArtifacts(targetDir, answers, artifactManifest) {
  console.log(
    `[artifacts] Resolving latest ${answers.releaseChannel} DITTOE runner release from ${answers.productReleaseRepository}...`,
  );
  const dittoeRelease = await resolveGithubRelease({
    repository: answers.productReleaseRepository,
    token: answers.productGithubToken,
    exactTag: answers.dittoeRunnerReleaseTag,
    tagPrefix: answers.releaseChannel === "dev"
      ? "dittoe-runner-dev-v"
      : "dittoe-runner-v",
  });
  console.log(`[artifacts] Selected DITTOE runner release ${dittoeRelease.tag_name}`);
  const dittoeRunner = await downloadVerifiedReleaseAsset({
    repository: answers.productReleaseRepository,
    release: dittoeRelease,
    token: answers.productGithubToken,
    assetPattern: /^dittoe-runner\.package\.tar\.gz$/,
    maxBytes: MAX_RUNNER_PACKAGE_BYTES,
  });
  const runnerPackage = await installRunnerPackage({
    bytes: dittoeRunner.bytes,
    expectedSha256: dittoeRunner.sha256,
    destination: path.join(targetDir, "docker", "runner"),
  });
  artifactManifest.artifacts.push({
    component: "dittoe-runner",
    repository: answers.productReleaseRepository,
    releaseTag: dittoeRelease.tag_name,
    asset: dittoeRunner.name,
    destination: "docker/runner",
    archiveSha256: dittoeRunner.sha256,
    sha256: runnerPackage.sha256,
    packageSha256: runnerPackage.packageSha256,
    packageFileCount: runnerPackage.fileCount,
    packageReleaseVersion: runnerPackage.manifest.releaseVersion,
  });
}

function requireToken(token, variableName) {
  if (!String(token ?? "").trim()) {
    throw new Error(
      `Private release access requires ${variableName} or the shared EVERYARROW_GITHUB_TOKEN.`,
    );
  }
}

async function resolveGithubRelease({ repository, token, exactTag = "", tagPrefix }) {
  if (!/^[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+$/.test(repository)) {
    throw new Error(`Invalid GitHub release repository '${repository}'. Expected owner/name.`);
  }

  if (exactTag) {
    return requestGithubJson(
      `https://api.github.com/repos/${repository}/releases/tags/${encodeURIComponent(exactTag)}`,
      token,
    );
  }

  const releases = await requestGithubJson(
    `https://api.github.com/repos/${repository}/releases?per_page=100`,
    token,
  );
  const matches = releases
    .filter((release) =>
      !release.draft
      && String(release.tag_name ?? "").startsWith(tagPrefix),
    )
    .sort((left, right) =>
      String(right.published_at ?? right.created_at)
        .localeCompare(String(left.published_at ?? left.created_at)),
    );
  if (!matches.length) {
    throw new Error(`No GitHub release in ${repository} matched tag prefix '${tagPrefix}'.`);
  }
  return matches[0];
}

async function downloadVerifiedReleaseAsset({
  repository,
  release,
  token,
  assetPattern,
  maxBytes,
}) {
  const assets = Array.isArray(release.assets) ? release.assets : [];
  const matches = assets.filter((asset) => assetPattern.test(String(asset.name ?? "")));
  if (matches.length !== 1) {
    throw new Error(
      `Release '${release.tag_name}' in ${repository} must contain exactly one asset matching ${assetPattern}; found ${matches.length}.`,
    );
  }

  const asset = matches[0];
  const checksumAssets = assets.filter((candidate) => candidate.name === `${asset.name}.sha256`);
  if (checksumAssets.length !== 1) {
    throw new Error(
      `Release '${release.tag_name}' must contain exactly one checksum asset '${asset.name}.sha256'; found ${checksumAssets.length}.`,
    );
  }
  const checksumAsset = checksumAssets[0];
  if (maxBytes && (!Number.isSafeInteger(asset.size) || asset.size <= 0 || asset.size > maxBytes)) {
    throw new Error(`Release asset '${asset.name}' exceeds the download limit or has invalid size metadata.`);
  }

  console.log(
    `[artifacts] Downloading ${asset.name} from ${repository}@${release.tag_name}...`,
  );
  const [bytes, checksumBytes] = await Promise.all([
    requestGithubAsset(asset.url, token, asset.name, maxBytes),
    requestGithubAsset(checksumAsset.url, token, "", 4096),
  ]);
  const expectedSha = checksumBytes.toString("utf8").trim().match(/^[a-fA-F0-9]{64}/)?.[0]?.toLowerCase();
  const actualSha = sha256(bytes);
  if (!expectedSha || expectedSha !== actualSha) {
    throw new Error(
      `Checksum verification failed for ${repository} release '${release.tag_name}' asset '${asset.name}'.`,
    );
  }
  console.log(
    `[artifacts] Verified ${asset.name} (${formatBytes(bytes.length)}, SHA-256 ${actualSha.slice(0, 12)}...)`,
  );

  return {
    name: asset.name,
    bytes,
    sha256: actualSha,
  };
}

async function requestGithubJson(url, token) {
  const body = await requestBuffer(url, {
    token,
    accept: "application/vnd.github+json",
  });
  try {
    return JSON.parse(body.toString("utf8"));
  } catch {
    throw new Error(`GitHub returned invalid JSON for ${url}.`);
  }
}

function requestGithubAsset(url, token, progressLabel = "", maxBytes) {
  return requestBuffer(url, {
    token,
    accept: "application/octet-stream",
    progressLabel,
    maxBytes,
  });
}

function requestBuffer(url, options = {}, redirectsRemaining = 5) {
  return new Promise((resolve, reject) => {
    const parsed = new URL(url);
    let receivedBytes = 0;
    let totalBytes = 0;
    const progressTimer = options.progressLabel
      ? setInterval(() => {
          const total = totalBytes > 0 ? ` / ${formatBytes(totalBytes)}` : "";
          console.log(
            `[artifacts] Downloading ${options.progressLabel}: ${formatBytes(receivedBytes)}${total}`,
          );
        }, 5_000)
      : null;
    progressTimer?.unref();
    const stopProgress = () => {
      if (progressTimer) {
        clearInterval(progressTimer);
      }
    };
    const headers = {
      Accept: options.accept ?? "*/*",
      "User-Agent": "create-everyarrow-installer",
      "X-GitHub-Api-Version": "2022-11-28",
    };
    if (options.token && parsed.hostname === "api.github.com") {
      headers.Authorization = `Bearer ${options.token}`;
    }

    const client = parsed.protocol === "https:" ? https : http;
    const request = client.get(parsed, { headers }, (response) => {
      const status = response.statusCode ?? 0;
      if (status >= 300 && status < 400 && response.headers.location) {
        response.resume();
        stopProgress();
        if (redirectsRemaining <= 0) {
          reject(new Error(`Too many redirects while downloading ${url}.`));
          return;
        }
        const nextUrl = new URL(response.headers.location, parsed).toString();
        requestBuffer(nextUrl, options, redirectsRemaining - 1).then(resolve, reject);
        return;
      }

      const chunks = [];
      response.on("error", (error) => {
        stopProgress();
        reject(error);
      });
      totalBytes = Number.parseInt(response.headers["content-length"] ?? "0", 10);
      if (options.maxBytes && totalBytes > options.maxBytes) {
        stopProgress();
        response.destroy(new Error("Release download exceeds its size limit."));
        reject(new Error("Release download exceeds its size limit."));
        return;
      }
      response.on("data", (chunk) => {
        receivedBytes += chunk.length;
        if (options.maxBytes && receivedBytes > options.maxBytes) {
          stopProgress();
          const error = new Error("Release download exceeds its size limit.");
          reject(error);
          response.destroy(error);
          return;
        }
        chunks.push(chunk);
      });
      response.on("end", () => {
        stopProgress();
        const body = Buffer.concat(chunks);
        if (status < 200 || status >= 300) {
          const detail = body.toString("utf8").slice(0, 500).trim();
          reject(new Error(`GitHub request failed (${status}) for ${url}${detail ? `: ${detail}` : ""}`));
          return;
        }
        resolve(body);
      });
    });
    request.setTimeout(30_000, () => request.destroy(new Error(`GitHub request timed out: ${url}`)));
    request.on("error", (error) => {
      stopProgress();
      reject(error);
    });
  });
}

async function latestMatchingFile(root, pattern) {
  const parts = pattern.split("/");
  const filePattern = parts.pop();
  const directory = path.join(root, ...parts);
  if (!existsSync(directory)) {
    return "";
  }
  const matcher = globMatcher(filePattern);
  const entries = await fs.readdir(directory);
  const matches = entries.filter((entry) => matcher(entry)).sort();
  return matches.length ? path.join(directory, matches.at(-1)) : "";
}

function globMatcher(pattern) {
  const escaped = pattern.replace(/[.+^${}()|[\]\\]/g, "\\$&").replace(/\*/g, ".*");
  return (value) => new RegExp(`^${escaped}$`).test(value);
}

function envFile(a, example) {
  const secret = (value, placeholder) => example ? placeholder : value;
  if (a.mode === "cloud") {
    return `# EveryArrow local Console + hosted platform backend
PROJECT_NAME=${a.projectName}
EVERYARROW_MODE=${a.mode}
EVERYARROW_INFRASTRUCTURE_MODE=${a.mode}
EVERYARROW_PRODUCT=${a.product}
EVERYARROW_PLUGINS=${a.plugins}
EVERYARROW_WORKSPACE_DIR=${a.workspaceDir}

CONSOLE_PORT=${a.consolePort}

EVERYARROW_PLATFORM_API_KEY=${secret(a.platformApiKey, "")}
EVERYARROW_REGISTRATION_STATE_FILE=/var/lib/everyarrow-registration/state.json
EVERYARROW_REGISTRATION_CLAIM_SECRET=${secret(a.registrationClaimSecret, "replace-with-a-random-installation-claim-secret")}
EVERYARROW_REGISTRATION_ALLOWED_ORIGINS=http://localhost:${a.consolePort},http://127.0.0.1:${a.consolePort}
EVERYARROW_CLOUD_BACKEND_URI=${a.cloudBackendUri}
EVERYARROW_CLOUD_KEYCLOAK_URL=${a.cloudKeycloakUrl}
EVERYARROW_CLOUD_KEYCLOAK_REALM=${a.keycloakRealm}
EVERYARROW_CLOUD_KEYCLOAK_CLIENT_ID=${a.keycloakClientId}
EVERYARROW_CLOUD_QUERY_PATH=${a.cloudQueryPath}
EVERYARROW_CLOUD_EVENT_PATH=${a.cloudEventPath}
EVERYARROW_CLOUD_SOCKET_URI=${a.cloudBackendUri}
EVERYARROW_CLOUD_SOCKET_PATH=${a.cloudSocketPath}
`;
  }

  return `# EveryArrow local Docker stack
PROJECT_NAME=${a.projectName}
EVERYARROW_MODE=${a.mode}
EVERYARROW_INFRASTRUCTURE_MODE=${a.mode}
EVERYARROW_PRODUCT=${a.product}
EVERYARROW_PLUGINS=${a.plugins}
EVERYARROW_WORKSPACE_DIR=${a.workspaceDir}
DITTOE_DOCKER_RUNNER_ENABLED=${a.dockerRunner}
DITTOE_DOCKER_RUNNER_ID=${a.dockerRunnerId}
DITTOE_DOCKER_POOL_SIZE=${a.dockerRunnerPoolSize}
DITTOE_DOCKER_RUNNER_MEMORY_MB=${a.dockerRunnerMemoryMb}
EVERYARROW_ENABLE_MFA=${a.enableMfa}
EVERYARROW_HOST_UID=${a.hostUid}
EVERYARROW_HOST_GID=${a.hostGid}

CONSOLE_PORT=${a.consolePort}
EVENT_MANAGER_PORT=${a.eventManagerPort}
POSTGRES_PORT=${a.postgresPort}
KEYCLOAK_PORT=${a.keycloakPort}

POSTGRES_DB=${a.dbName}
POSTGRES_USER=${a.dbUser}
POSTGRES_PASSWORD=${secret(a.dbPassword, "change-me-local-db-password")}
EVERYARROW_DB_RUNTIME_USER=${a.dbRuntimeUser}
EVERYARROW_DB_RUNTIME_PASSWORD=${secret(a.dbRuntimePassword, "change-me-runtime-db-password")}
EVERYARROW_DB_DEMO_USER=${a.dbDemoUser}
EVERYARROW_DB_DEMO_PASSWORD=${secret(a.dbDemoPassword, "change-me-demo-db-password")}
EVERYARROW_DEMO_SOURCE_DB=${LOCAL_DEMO_SOURCE_DB}
EVERYARROW_DEMO_TARGET_DB=${LOCAL_DEMO_TARGET_DB}

KEYCLOAK_REALM=${a.keycloakRealm}
KEYCLOAK_CLIENT_ID=${a.keycloakClientId}
KEYCLOAK_LOGIN_THEME=${KEYCLOAK_THEME_NAME}
KEYCLOAK_ADMIN=${a.keycloakAdminUser}
KEYCLOAK_ADMIN_PASSWORD=${secret(a.keycloakAdminPassword, "change-me-keycloak-admin-password")}
KEYCLOAK_DB_PASSWORD=${secret(a.keycloakDbPassword, "change-me-keycloak-db-password")}
ARTEMIS_USER=${a.artemisUser}
ARTEMIS_PASSWORD=${secret(a.artemisPassword, "change-me-artemis-password")}
EVERYARROW_OWNER_EMAIL=${a.adminEmail}
EVERYARROW_OWNER_PASSWORD=${secret(a.adminPassword, "change-me-owner-password")}
EVERYARROW_OWNER_SUBJECT=${a.adminSubject}

EA_EVENT_MANAGER_SERVICE_API_KEY=${secret(a.serviceApiKey, "ea_svc_change-me")}
EA_EXECUTION_CREDITS_MODE=allowing
EVERYARROW_OWNER_API_KEY=${secret(a.adminApiKey, "ea_user_change-me")}
EVERYARROW_PLATFORM_API_KEY=${secret(a.platformApiKey, "ea_platform_change-me")}

EVERYARROW_CLOUD_BACKEND_URI=${a.cloudBackendUri}
EVERYARROW_CLOUD_QUERY_PATH=${a.cloudQueryPath}
EVERYARROW_CLOUD_EVENT_PATH=${a.cloudEventPath}
EVERYARROW_CLOUD_SOCKET_URI=${a.cloudBackendUri}
EVERYARROW_CLOUD_SOCKET_PATH=${a.cloudSocketPath}

AWS_PROFILE=${a.awsProfile}
AWS_REGION=${a.awsRegion}
AWS_ACCESS_KEY_ID=${secret(a.awsAccessKeyId, "")}
AWS_SECRET_ACCESS_KEY=${secret(a.awsSecretAccessKey, "")}
AWS_SESSION_TOKEN=${secret(a.awsSessionToken, "")}
AWS_CREDENTIAL_EXPIRATION=${secret(a.awsCredentialExpiration, "")}
AWS_S3_BUCKET=${a.awsS3Bucket}
S3_BUCKET_NAME=${a.awsS3Bucket}

# Optional AdventureWorks cloud-demo connections. These values are injected at
# runtime and are never baked into an image. KMS is not required.
EA_CONNECTION_AWS_ACCESS_KEY_ID=${secret(a.awsAccessKeyId, "")}
EA_CONNECTION_AWS_SECRET_ACCESS_KEY=${secret(a.awsSecretAccessKey, "")}
EA_CONNECTION_AWS_SESSION_TOKEN=${secret(a.awsSessionToken, "")}
EA_CONNECTION_AWS_REGION=${a.awsRegion}
EA_CONNECTION_DEMO_S3_BUCKET=${a.demoS3Bucket}
EA_CONNECTION_DEMO_S3_PREFIX=${a.demoS3Prefix}
EA_CONNECTION_BIGQUERY_SERVICE_ACCOUNT_KEY=${secret(a.demoBigQueryServiceAccountKey, "")}
EA_CONNECTION_BIGQUERY_PROJECT=${a.demoBigQueryProject}
EA_CONNECTION_BIGQUERY_DATASET=${a.demoBigQueryDataset}

SWARM_AMQ_HOST=${a.swarmAmqHost}
SWARM_AMQ_BIND_ADDRESS=${a.swarmAmqBindAddress}
SWARM_EC2_AMI_ID=${a.swarmEc2AmiId}
SWARM_EC2_INSTANCE_TYPE=${a.swarmEc2InstanceType}
SWARM_EC2_SECURITY_GROUP=${a.swarmEc2SecurityGroup}
SWARM_EC2_IAM_ROLE=${a.swarmEc2IamRole}
SWARM_EC2_KEY_NAME=${a.swarmEc2KeyName}
SWARM_EC2_SUBNET_ID=${a.swarmEc2SubnetId}
SWARM_EC2_VOLUME_SIZE=${a.swarmEc2VolumeSize}
SWARM_RUNNER_QUEUE=${a.swarmRunnerQueue}
EFS_MOUNT_PATH=${a.efsMountPath}
EFS_FILE_SYSTEM_ID=${a.efsFileSystemId}
EFS_ACCESS_POINT_ID=${a.efsAccessPointId}
`;
}

function composeFile(a) {
  if (a.mode === "cloud") {
    return cloudComposeFile(a);
  }

  return `services:
  postgres:
${postgresComposeImageBlock()}
    environment:
      POSTGRES_DB: \${POSTGRES_DB}
      POSTGRES_USER: \${POSTGRES_USER}
      POSTGRES_PASSWORD: \${POSTGRES_PASSWORD}
    ports:
      - "127.0.0.1:\${POSTGRES_PORT}:5432"
    volumes:
      - postgres-data:/var/lib/postgresql/data
      - ./docker/initdb:/docker-entrypoint-initdb.d:ro
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -h 127.0.0.1 -U \${POSTGRES_USER} -d \${POSTGRES_DB}"]
      interval: 10s
      timeout: 5s
      retries: 12
    restart: always

  database-access-bootstrap:
    image: ${LOCAL_POSTGRES_IMAGE}
    pull_policy: never
    depends_on:
      postgres:
        condition: service_healthy
    entrypoint: ["/bin/bash", "/opt/everyarrow/bootstrap-access.sh"]
    environment:
      PGHOST: postgres
      PGPORT: 5432
      PGDATABASE: \${POSTGRES_DB}
      PGUSER: \${POSTGRES_USER}
      PGPASSWORD: \${POSTGRES_PASSWORD}
      EVERYARROW_DB_RUNTIME_PASSWORD: \${EVERYARROW_DB_RUNTIME_PASSWORD}
      EVERYARROW_DB_DEMO_PASSWORD: \${EVERYARROW_DB_DEMO_PASSWORD}
    volumes:
      - ./docker/database/bootstrap-access.sh:/opt/everyarrow/bootstrap-access.sh:ro
      - ./docker/initdb/04-30_everyarrow_privileges.sql:/opt/everyarrow/30_everyarrow_privileges.sql:ro
    restart: "no"

${keycloakComposeServices()}

  keycloak-identity-bootstrap:
    image: ${LOCAL_POSTGRES_IMAGE}
    pull_policy: never
    depends_on:
      postgres:
        condition: service_healthy
      database-access-bootstrap:
        condition: service_completed_successfully
      keycloak-bootstrap:
        condition: service_completed_successfully
    entrypoint: ["/bin/bash", "/opt/everyarrow/sync-identity.sh"]
    environment:
      PGHOST: postgres
      PGPORT: 5432
      PGDATABASE: \${POSTGRES_DB}
      PGUSER: \${EVERYARROW_DB_RUNTIME_USER}
      PGPASSWORD: \${EVERYARROW_DB_RUNTIME_PASSWORD}
      EVERYARROW_OWNER_PRINCIPAL_ID: ${INSTALLATION_OWNER_PRINCIPAL_ID}
    volumes:
      - ./docker/keycloak/sync-identity.sh:/opt/everyarrow/sync-identity.sh:ro
      - ./docker/keycloak/runtime:/runtime:ro
    restart: "no"

  artemis:
${artemisComposeImageBlock()}
    environment:
      ARTEMIS_USER: \${ARTEMIS_USER}
      ARTEMIS_PASSWORD: \${ARTEMIS_PASSWORD}
      ANONYMOUS_LOGIN: "false"
      EXTRA_ARGS: "--no-web --no-amqp-acceptor --no-mqtt-acceptor --no-stomp-acceptor --no-hornetq-acceptor"
    expose:
      - "61616"
${artemisHostPort(a)}
    networks:
      - broker-internal
    volumes:
      - artemis-data:/var/lib/artemis-instance
    restart: always

  installation-identity-permissions:
    image: ${PLATFORM_IMAGES.java}
    user: "0:0"
    entrypoint: ["/bin/sh", "-c"]
    command: ["chown -R 10001:10001 /identity/event-manager && chown -R \${EVERYARROW_HOST_UID:-1000}:\${EVERYARROW_HOST_GID:-1000} /identity/dittoe-runner && chmod 700 /identity/event-manager /identity/dittoe-runner"]
    volumes:
      - event-manager-identity:/identity/event-manager
      - dittoe-runner-identity:/identity/dittoe-runner
    restart: "no"

  event-manager:
    build:
      context: ${yamlQuote(a.eventManagerContext)}
      dockerfile: Dockerfile
    image: everyarrow/event-manager:local
    # Includes the current log: five files of up to 4 GiB, approximately 20 GiB total.
    logging:
      driver: json-file
      options:
        max-size: "4g"
        max-file: "5"
    entrypoint: ["/bin/sh", "-c", "umask 000 && exec everyarrow-event-manager"]
    group_add:
      - "\${EVERYARROW_HOST_GID:-1000}"
    depends_on:
      installation-identity-permissions:
        condition: service_completed_successfully
      postgres:
        condition: service_healthy
      database-access-bootstrap:
        condition: service_completed_successfully
      keycloak-identity-bootstrap:
        condition: service_completed_successfully
      artemis:
        condition: service_started
    environment:
      EVENT_ENGINE_HTTP_HOST: 0.0.0.0
      EVENT_ENGINE_HTTP_PORT: 8080
      EA_INSTALLATION_STATE_DIRECTORY: /var/lib/everyarrow/identity
      EA_ENV_FILE: /opt/everyarrow/event-manager/config/ea.env
      EA_EVENT_MANAGER_MODE: database
      EA_EXECUTION_CREDITS_MODE: \${EA_EXECUTION_CREDITS_MODE:-allowing}
      EA_MANAGED_CONFIGURATION_ENABLED: "true"
      EA_PLUGINS: \${EVERYARROW_PLUGINS}
      EA_PLUGIN_JAR_SOURCE: /opt/everyarrow/event-manager/plugin-jars
      EA_PLUGIN_ROOT: /opt/everyarrow/event-manager/plugins
      EA_EVENT_MANAGER_SERVICE_API_KEY: \${EA_EVENT_MANAGER_SERVICE_API_KEY}
      EA_ALLOW_PLAINTEXT_DB: "true"
      DITTOE_ALLOWED_FILE_ROOTS: /workspace
      DITTOE_TEMP_DIR: /workspace/.tmp
      DB_SSL_MODE: allow
      EA_CONNECTION_AWS_ACCESS_KEY_ID: \${EA_CONNECTION_AWS_ACCESS_KEY_ID:-}
      EA_CONNECTION_AWS_SECRET_ACCESS_KEY: \${EA_CONNECTION_AWS_SECRET_ACCESS_KEY:-}
      EA_CONNECTION_AWS_SESSION_TOKEN: \${EA_CONNECTION_AWS_SESSION_TOKEN:-}
      EA_CONNECTION_AWS_REGION: \${EA_CONNECTION_AWS_REGION:-}
      EA_CONNECTION_DEMO_S3_BUCKET: \${EA_CONNECTION_DEMO_S3_BUCKET:-}
      EA_CONNECTION_DEMO_S3_PREFIX: \${EA_CONNECTION_DEMO_S3_PREFIX:-}
      EA_CONNECTION_BIGQUERY_SERVICE_ACCOUNT_KEY: \${EA_CONNECTION_BIGQUERY_SERVICE_ACCOUNT_KEY:-}
      EA_CONNECTION_BIGQUERY_PROJECT: \${EA_CONNECTION_BIGQUERY_PROJECT:-}
      EA_CONNECTION_BIGQUERY_DATASET: \${EA_CONNECTION_BIGQUERY_DATASET:-}
${eventManagerLocalEnvironment(a)}
${eventManagerAwsEnvironment(a)}
    networks:
      - default
      - broker-internal
    ports:
      - "127.0.0.1:\${EVENT_MANAGER_PORT}:8080"
    volumes:
      - event-manager-identity:/var/lib/everyarrow/identity
      - ./docker/config:/opt/everyarrow/event-manager/config:ro
      - ./docker/plugin-jars:/opt/everyarrow/event-manager/plugin-jars:ro
      - ./\${EVERYARROW_WORKSPACE_DIR}:/workspace:rw
${eventManagerAwsVolume(a)}
    restart: always

${dockerRunnerService(a)}
${consoleComposeService("event-manager")}

volumes:
  event-manager-identity:
  dittoe-runner-identity:
  postgres-data:
  keycloak-postgres-data:
  artemis-data:

networks:
  default:
  identity-internal:
    internal: true
  broker-internal:
    internal: true
`;
}

function eventManagerLocalEnvironment(a) {
  return a.mode === "local" ? "      EA_PERCH_RUNTIME_ENV: local" : "";
}

function artemisHostPort(a) {
  if (a.mode !== "aws") {
    return "";
  }
  return `    ports:
      - "\${SWARM_AMQ_BIND_ADDRESS}:61616:61616"`;
}

function eventManagerAwsEnvironment(a) {
  if (a.mode !== "aws") {
    return "";
  }
  return `      AWS_PROFILE: \${AWS_PROFILE}
      AWS_REGION: \${AWS_REGION}
      AWS_DEFAULT_REGION: \${AWS_REGION}
      AWS_ACCESS_KEY_ID: \${AWS_ACCESS_KEY_ID}
      AWS_SECRET_ACCESS_KEY: \${AWS_SECRET_ACCESS_KEY}
      AWS_SESSION_TOKEN: \${AWS_SESSION_TOKEN}
      AWS_SDK_LOAD_CONFIG: "true"
      AWS_CONFIG_FILE: /aws/config
      AWS_SHARED_CREDENTIALS_FILE: /aws/credentials`;
}

function eventManagerAwsVolume(a) {
  return a.mode === "aws" ? "      - ${HOME}/.aws:/aws:ro" : "";
}

function dockerRunnerService(a) {
  if (!a.dockerRunner) {
    return "";
  }
  return `  dittoe-runner:
    image: ${PLATFORM_IMAGES.java}
    user: "\${EVERYARROW_HOST_UID:-1000}:\${EVERYARROW_HOST_GID:-1000}"
    depends_on:
      installation-identity-permissions:
        condition: service_completed_successfully
      artemis:
        condition: service_started
      event-manager:
        condition: service_started
    working_dir: /workspace/.runner
    command: ["/bin/sh", "-c", "sha256sum --check dittoe-runner.package.sha256 && mkdir -p /workspace/.tmp/dittoe-runner && exec java -jar dittoe-runner.jar"]
    stop_signal: SIGTERM
    stop_grace_period: ${runnerDeploymentShutdownAllowanceSeconds()}s
    environment:
      EA_INSTALLATION_STATE_DIRECTORY: /var/lib/everyarrow/identity
      EA_PERCH_RUNTIME_ENV: local
      EA_EXECUTION_CREDITS_MODE: \${EA_EXECUTION_CREDITS_MODE:-allowing}
      JAVA_TOOL_OPTIONS: "-XX:MaxRAMPercentage=20"
      EA_MANAGED_CONFIGURATION_ENABLED: "true"
      DB_SSL_MODE: allow
      DITTOE_ENGINE_HEAP_PERCENT: "50"
      DITTOE_ALLOWED_FILE_ROOTS: /workspace
      DITTOE_TEMP_DIR: /workspace/.tmp
    networks:
      - default
      - broker-internal
    volumes:
      - dittoe-runner-identity:/var/lib/everyarrow/identity
      - ./docker/runner:/workspace/.runner:ro
      - ./\${EVERYARROW_WORKSPACE_DIR}:/workspace:rw
    deploy:
      replicas: \${DITTOE_DOCKER_POOL_SIZE:-1}
      resources:
        limits:
          memory: \${DITTOE_DOCKER_RUNNER_MEMORY_MB:-768}M
    healthcheck:
      test: ["CMD", "java", "-jar", "dittoe-runner.jar", "--healthcheck"]
      interval: 30s
      timeout: 5s
      retries: 3
      start_period: 30s
    logging:
      driver: json-file
      options:
        max-size: "10m"
        max-file: "5"
    restart: always

`;
}

function dockerRunnerPoolSize(a) {
  if (a.swarmRunnerProvider !== "DOCKER") {
    return 0;
  }
  const totalMemoryMb = Math.floor(os.totalmem() / 1024 / 1024);
  const usableMemoryMb = Math.max(a.dockerRunnerMemoryMb, totalMemoryMb - a.dockerRunnerReservedMemoryMb);
  return Math.max(1, Math.min(a.dockerRunnerPoolMax, Math.floor(usableMemoryMb / a.dockerRunnerMemoryMb)));
}

function consoleComposeService(dependency) {
  return `  console-ui:
    image: ${PLATFORM_IMAGES.nginx}
    depends_on:
      ${dependency}:
        condition: service_started
    entrypoint: ["/bin/sh", "-c"]
    command: ["rm -rf /usr/share/nginx/html/* && tar -xzf /release/console.tar.gz -C /usr/share/nginx/html && cp /runtime/config.js /usr/share/nginx/html/config.js && exec nginx -g 'daemon off;'"]
    ports:
      - "127.0.0.1:\${CONSOLE_PORT}:80"
    volumes:
      - ./docker/console/console.tar.gz:/release/console.tar.gz:ro
      - ./docker/console/config.js:/runtime/config.js:ro
      - ./docker/console/default.conf:/etc/nginx/conf.d/default.conf:ro
    restart: always
`;
}

function cloudComposeFile(a) {
  return `services:
  cloud-api-proxy:
    image: ${PLATFORM_IMAGES.node}
    working_dir: /app
    command: ["node", "/app/api-key-proxy.mjs"]
    dns:
      - 1.1.1.1
      - 8.8.8.8
    environment:
      EVERYARROW_CLOUD_BACKEND_URI: \${EVERYARROW_CLOUD_BACKEND_URI}
      EVERYARROW_PLATFORM_API_KEY: \${EVERYARROW_PLATFORM_API_KEY:-}
      EVERYARROW_REGISTRATION_STATE_FILE: \${EVERYARROW_REGISTRATION_STATE_FILE:-/var/lib/everyarrow-registration/state.json}
      EVERYARROW_REGISTRATION_CLAIM_SECRET: \${EVERYARROW_REGISTRATION_CLAIM_SECRET}
      EVERYARROW_REGISTRATION_ALLOWED_ORIGINS: \${EVERYARROW_REGISTRATION_ALLOWED_ORIGINS}
    volumes:
      - ./docker/cloud-proxy/api-key-proxy.mjs:/app/api-key-proxy.mjs:ro
      - registration-state:/var/lib/everyarrow-registration
    restart: always

${consoleComposeService("cloud-api-proxy")}

volumes:
  registration-state:
`;
}

function cloudApiKeyProxyScript() {
  return `import {
  createCipheriv,
  createDecipheriv,
  createHash,
  randomBytes,
  timingSafeEqual,
} from "node:crypto";
import fs from "node:fs/promises";
import http from "node:http";
import path from "node:path";
import { Readable } from "node:stream";

const backend = new URL(process.env.EVERYARROW_CLOUD_BACKEND_URI || "");
const stateFile =
  process.env.EVERYARROW_REGISTRATION_STATE_FILE
  || "/var/lib/everyarrow-registration/state.json";
const bootstrapApiKey = normalizedApiKey(process.env.EVERYARROW_PLATFORM_API_KEY);
const installationClaimSecret =
  String(process.env.EVERYARROW_REGISTRATION_CLAIM_SECRET || "").trim();
const listenPort = Number(process.env.EVERYARROW_CLOUD_PROXY_PORT || 8080);
const allowedRegistrationOrigins = new Set(
  String(process.env.EVERYARROW_REGISTRATION_ALLOWED_ORIGINS || "")
    .split(",")
    .map((value) => value.trim())
    .filter(Boolean)
    .map((value) => new URL(value).origin),
);
const upstreamTimeoutMs = 120000;
const registrationBodyLimit = 64 * 1024;
const platformBodyLimit = 2 * 1024 * 1024;
const registrationRoutes = new Map([
  ["/ea-registration/status", "GET"],
  ["/ea-registration/start", "POST"],
  ["/ea-registration/verify", "POST"],
  ["/ea-registration/activate", "POST"],
]);
const recoveryRoutes = new Map([
  ["/ea-registration/recovery/start", "POST"],
  ["/ea-registration/recovery/verify", "POST"],
  ["/ea-registration/recovery/activate", "POST"],
]);
const exactPlatformRoutes = new Set([
  "/ea-console/query",
  "/ea-console/event",
  "/foundry/query",
  "/foundry/event",
]);
const allowedGeneratedMethods = new Set([
  "GET",
  "POST",
  "PUT",
  "PATCH",
  "DELETE",
  "OPTIONS",
]);

if (!["http:", "https:"].includes(backend.protocol)) {
  console.error("cloud-api-proxy: EVERYARROW_CLOUD_BACKEND_URI must be HTTP or HTTPS");
  process.exit(1);
}
if (installationClaimSecret.length < 32) {
  console.error("cloud-api-proxy: EVERYARROW_REGISTRATION_CLAIM_SECRET must contain at least 32 characters");
  process.exit(1);
}
if (!Number.isInteger(listenPort) || listenPort < 1 || listenPort > 65535) {
  console.error("cloud-api-proxy: EVERYARROW_CLOUD_PROXY_PORT must be a valid TCP port");
  process.exit(1);
}

let registrationState = await readRegistrationState();
let registrationMutation = Promise.resolve();

function normalizedApiKey(value) {
  const candidate = String(value || "").trim();
  return candidate && candidate !== "ea_platform_change-me" ? candidate : "";
}

async function readRegistrationState() {
  try {
    const parsed = JSON.parse(await fs.readFile(stateFile, "utf8"));
    const platformApiKey = normalizedApiKey(parsed.platformApiKey);
    if (platformApiKey) {
      return {
        ...parsed,
        version: 2,
        phase: ["RECOVERY_PENDING", "RECOVERY_VERIFIED"].includes(parsed.phase)
          ? parsed.phase
          : "ACTIVE",
        platformApiKey,
        installation: safeInstallation(parsed.installation),
      };
    }
    if (
      ["CLAIM_PENDING", "VERIFIED"].includes(parsed.phase)
      && typeof parsed.registrationId === "string"
      && parsed.registrationId
    ) {
      return { ...parsed, version: 2 };
    }
    return null;
  } catch (error) {
    if (error.code !== "ENOENT") {
      console.error("cloud-api-proxy: registration state could not be loaded");
    }
    return null;
  }
}

function currentApiKey() {
  return bootstrapApiKey || registrationState?.platformApiKey || "";
}

function currentPhase() {
  if (registrationState?.phase) {
    return registrationState.phase;
  }
  return currentApiKey() ? "ACTIVE" : "UNINITIALIZED";
}

function digest(value) {
  return createHash("sha256").update(String(value || ""), "utf8").digest();
}

function secretsEqual(actual, expected) {
  const actualDigest = digest(actual);
  const expectedDigest = digest(expected);
  return timingSafeEqual(actualDigest, expectedDigest);
}

function protectActivationKey(value) {
  const iv = randomBytes(12);
  const cipher = createCipheriv(
    "aes-256-gcm",
    digest("activation:" + installationClaimSecret),
    iv,
  );
  const ciphertext = Buffer.concat([
    cipher.update(String(value || ""), "utf8"),
    cipher.final(),
  ]);
  return {
    iv: iv.toString("base64"),
    ciphertext: ciphertext.toString("base64"),
    authTag: cipher.getAuthTag().toString("base64"),
  };
}

function recoverActivationKey(protectedValue) {
  try {
    const decipher = createDecipheriv(
      "aes-256-gcm",
      digest("activation:" + installationClaimSecret),
      Buffer.from(protectedValue.iv, "base64"),
    );
    decipher.setAuthTag(Buffer.from(protectedValue.authTag, "base64"));
    return Buffer.concat([
      decipher.update(Buffer.from(protectedValue.ciphertext, "base64")),
      decipher.final(),
    ]).toString("utf8");
  } catch {
    throw Object.assign(new Error("activation_state_invalid"), { status: 409 });
  }
}

function hasInstallationClaim(req) {
  return secretsEqual(
    firstHeader(req.headers["x-everyarrow-installation-claim"]),
    installationClaimSecret,
  );
}

function serializeRegistrationMutation(operation) {
  const pending = registrationMutation.then(operation, operation);
  registrationMutation = pending.catch(() => undefined);
  return pending;
}

async function persistRegistrationState(state) {
  await fs.mkdir(path.dirname(stateFile), { recursive: true, mode: 0o700 });
  const temporaryFile = stateFile + ".tmp";
  await fs.writeFile(temporaryFile, JSON.stringify(state), { mode: 0o600 });
  await fs.rename(temporaryFile, stateFile);
  registrationState = state;
}

function safeInstallation(value) {
  if (!value || typeof value !== "object" || Array.isArray(value)) {
    return undefined;
  }
  const result = {};
  for (const key of ["installationId", "customerNumber", "customerName"]) {
    if (typeof value[key] === "string" && value[key].trim()) {
      result[key] = value[key];
    }
  }
  return Object.keys(result).length ? result : undefined;
}

function sendJson(res, status, body, extraHeaders = {}) {
  res.writeHead(status, {
    "cache-control": "no-store",
    "content-type": "application/json; charset=utf-8",
    "x-content-type-options": "nosniff",
    ...extraHeaders,
  });
  res.end(JSON.stringify(body));
}

function firstHeader(value) {
  return Array.isArray(value) ? value[0] || "" : value || "";
}

function hasAllowedCsrfOrigin(req) {
  const origin = firstHeader(req.headers.origin);
  const forwardedHost = firstHeader(req.headers["x-forwarded-host"]);
  const requestHost = forwardedHost || firstHeader(req.headers.host);
  if (!origin || !requestHost) {
    return false;
  }
  try {
    const parsedOrigin = new URL(origin);
    return allowedRegistrationOrigins.has(parsedOrigin.origin)
      && parsedOrigin.host.toLowerCase() === requestHost.toLowerCase();
  } catch {
    return false;
  }
}

function bearerToken(req) {
  const authorization =
    firstHeader(req.headers.authorization)
    || firstHeader(req.headers["x-everyarrow-authorization"]);
  return /^Bearer\\s+\\S+$/i.test(authorization) ? authorization : "";
}

function allowedPlatformRequest(pathname, method) {
  if (exactPlatformRoutes.has(pathname)) {
    return method === "POST";
  }
  if (pathname.startsWith("/foundry/generated/")) {
    return allowedGeneratedMethods.has(method);
  }
  if (pathname.startsWith("/socket.io/")) {
    return method === "GET" || method === "POST";
  }
  return false;
}

async function readBody(req, maximumBytes) {
  const declaredLength = Number(firstHeader(req.headers["content-length"]) || 0);
  if (declaredLength > maximumBytes) {
    throw Object.assign(new Error("request_body_too_large"), { status: 413 });
  }

  const chunks = [];
  let received = 0;
  for await (const chunk of req) {
    received += chunk.length;
    if (received > maximumBytes) {
      throw Object.assign(new Error("request_body_too_large"), { status: 413 });
    }
    chunks.push(chunk);
  }
  return Buffer.concat(chunks);
}

function parseJsonBody(body) {
  try {
    const parsed = JSON.parse(body.toString("utf8"));
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
      throw new Error("invalid_registration_json");
    }
    return parsed;
  } catch {
    throw Object.assign(new Error("invalid_registration_json"), { status: 400 });
  }
}

function registrationId(body) {
  return typeof body.registrationId === "string"
    ? body.registrationId.trim()
    : "";
}

function requireRegistrationId(body, expected) {
  if (!expected || registrationId(body) !== expected) {
    throw Object.assign(new Error("registration_state_conflict"), { status: 409 });
  }
}

function expiresAt(seconds, fallbackSeconds = 900) {
  const parsed = Number(seconds);
  const durationSeconds = Number.isFinite(parsed) && parsed > 0
    ? Math.min(parsed, 3600)
    : fallbackSeconds;
  return new Date(Date.now() + durationSeconds * 1000).toISOString();
}

function isExpired(value) {
  const timestamp = Date.parse(String(value || ""));
  return Number.isFinite(timestamp) && timestamp <= Date.now();
}

function upstreamHeaders(req, body, bearer, apiKey) {
  const headers = {
    accept: firstHeader(req.headers.accept) || "application/json",
    "content-length": String(body.length),
  };
  const contentType = firstHeader(req.headers["content-type"]);
  if (contentType) {
    headers["content-type"] = contentType;
  }
  if (bearer) {
    headers.authorization = bearer;
    headers["x-everyarrow-authorization"] = bearer;
  }
  if (apiKey) {
    headers["x-api-key"] = apiKey;
    headers["x-everyarrow-api-key"] = apiKey;
  }
  return headers;
}

async function upstreamRequest(req, requestTarget, body, bearer = "", apiKey = "") {
  const target = new URL(requestTarget, backend);
  if (target.origin !== backend.origin) {
    throw Object.assign(new Error("invalid_request_target"), { status: 400 });
  }
  return fetch(target, {
    method: req.method,
    headers: upstreamHeaders(req, body, bearer, apiKey),
    body: body.length ? body : undefined,
    redirect: "manual",
    signal: AbortSignal.timeout(upstreamTimeoutMs),
  });
}

async function upstreamJson(upstream) {
  const bytes = Buffer.from(await upstream.arrayBuffer());
  if (bytes.length > registrationBodyLimit) {
    throw Object.assign(new Error("registration_response_too_large"), { status: 502 });
  }
  try {
    return bytes.length ? JSON.parse(bytes.toString("utf8")) : {};
  } catch {
    throw Object.assign(new Error("invalid_registration_response"), { status: 502 });
  }
}

function safeRegistrationError(body) {
  for (const key of ["error", "error_description", "message"]) {
    if (typeof body?.[key] === "string" && body[key].trim()) {
      return { error: body[key] };
    }
  }
  return { error: "registration_request_failed" };
}

function safeRegistrationResponse(pathname, body) {
  if (pathname.endsWith("/start")) {
    return {
      registrationId: String(body.registrationId || ""),
      deliveryChannel: body.deliveryChannel === "sms" ? "sms" : "email",
      destinationHint: String(body.destinationHint || ""),
      expiresInSeconds: Number(body.expiresInSeconds || 0),
    };
  }
  return {
    verified: body.verified === true,
    ...(typeof body.activationKey === "string"
      ? { activationKey: body.activationKey }
      : {}),
  };
}

async function persistActivation(body, recovery = false) {
  const platformApiKey = normalizedApiKey(
    body.platformApiKey || body.credentials?.platformApiKey,
  );
  if (!platformApiKey) {
    throw Object.assign(new Error("invalid_activation_response"), { status: 502 });
  }

  const installation = safeInstallation(body.installation || body);
  const state = {
    version: 2,
    phase: "ACTIVE",
    registeredAt: new Date().toISOString(),
    ...(recovery ? { recoveredAt: new Date().toISOString() } : {}),
    platformApiKey,
    ...(installation ? { installation } : {}),
  };
  await persistRegistrationState(state);
  return installation;
}

async function handleRegistration(req, res, pathname, requestTarget) {
  const expectedMethod = registrationRoutes.get(pathname);
  if (req.method !== expectedMethod) {
    sendJson(res, 405, { error: "method_not_allowed" }, { allow: expectedMethod });
    return;
  }

  if (req.method === "GET") {
    const installation = registrationState?.installation;
    sendJson(res, 200, {
      registered: Boolean(currentApiKey()),
      phase: currentPhase(),
      recoveryInProgress: currentPhase().startsWith("RECOVERY_"),
      ...(["CLAIM_PENDING", "VERIFIED"].includes(currentPhase())
        ? { registrationId: registrationState?.registrationId }
        : {}),
      ...(["RECOVERY_PENDING", "RECOVERY_VERIFIED"].includes(currentPhase())
        ? { registrationId: registrationState?.recoveryRegistrationId }
        : {}),
      ...(installation ? { installation } : {}),
    });
    return;
  }

  if (!hasAllowedCsrfOrigin(req)) {
    sendJson(res, 403, { error: "registration_csrf_origin_rejected" });
    return;
  }

  if (!hasInstallationClaim(req)) {
    sendJson(res, 403, { error: "installation_claim_required" });
    return;
  }

  const body = await readBody(req, registrationBodyLimit);
  if (!firstHeader(req.headers["content-type"]).toLowerCase().startsWith("application/json")) {
    sendJson(res, 415, { error: "registration_requires_json" });
    return;
  }

  await serializeRegistrationMutation(async () => {
    await handleRegistrationMutation(req, res, pathname, requestTarget, body);
  });
}

async function handleRegistrationMutation(req, res, pathname, requestTarget, body) {
  // Origin prevents browser CSRF. The generated claim secret proves local
  // installation possession and is never forwarded to the hosted service.
  if (currentApiKey()) {
    sendJson(res, 409, { error: "installation_already_registered" });
    return;
  }

  const requestBody = parseJsonBody(body);
  const phase = currentPhase();
  if (pathname.endsWith("/start")) {
    if (
      phase !== "UNINITIALIZED"
      && !(phase === "CLAIM_PENDING" && isExpired(registrationState?.expiresAt))
    ) {
      sendJson(res, 409, { error: "registration_state_conflict" });
      return;
    }
  } else if (pathname.endsWith("/verify")) {
    if (phase !== "CLAIM_PENDING" || isExpired(registrationState?.expiresAt)) {
      sendJson(res, 409, { error: "registration_state_conflict" });
      return;
    }
    requireRegistrationId(requestBody, registrationState.registrationId);
  } else if (pathname.endsWith("/activate")) {
    if (phase !== "VERIFIED" || isExpired(registrationState?.expiresAt)) {
      sendJson(res, 409, { error: "registration_state_conflict" });
      return;
    }
    requireRegistrationId(requestBody, registrationState.registrationId);
  }

  const upstreamBody = pathname.endsWith("/activate")
    ? Buffer.from(JSON.stringify({
        ...requestBody,
        activationKey: recoverActivationKey(registrationState.protectedActivationKey),
      }))
    : body;
  const upstream = await upstreamRequest(req, requestTarget, upstreamBody);
  const responseBody = await upstreamJson(upstream);
  if (!upstream.ok) {
    const retryAfter = upstream.headers.get("retry-after");
    sendJson(
      res,
      upstream.status,
      safeRegistrationError(responseBody),
      retryAfter ? { "retry-after": retryAfter } : {},
    );
    return;
  }

  if (pathname.endsWith("/start")) {
    const response = safeRegistrationResponse(pathname, responseBody);
    if (!response.registrationId) {
      throw Object.assign(new Error("invalid_registration_response"), { status: 502 });
    }
    await persistRegistrationState({
      version: 2,
      phase: "CLAIM_PENDING",
      registrationId: response.registrationId,
      startedAt: new Date().toISOString(),
      expiresAt: expiresAt(response.expiresInSeconds),
    });
    sendJson(res, upstream.status, response);
    return;
  }

  if (pathname.endsWith("/verify")) {
    const response = safeRegistrationResponse(pathname, responseBody);
    if (!response.verified || !response.activationKey) {
      throw Object.assign(new Error("invalid_registration_response"), { status: 502 });
    }
    await persistRegistrationState({
      version: 2,
      phase: "VERIFIED",
      registrationId: registrationState.registrationId,
      verifiedAt: new Date().toISOString(),
      expiresAt: expiresAt(responseBody.expiresInSeconds),
      protectedActivationKey: protectActivationKey(response.activationKey),
    });
    sendJson(res, upstream.status, { verified: true });
    return;
  }

  if (pathname.endsWith("/activate")) {
    const installation = await persistActivation(responseBody);
    sendJson(res, 200, {
      registered: true,
      ...(installation ? { installation } : {}),
    });
    return;
  }

  sendJson(res, upstream.status, safeRegistrationResponse(pathname, responseBody));
}

async function handleRecovery(req, res, pathname, requestTarget) {
  const expectedMethod = recoveryRoutes.get(pathname);
  if (req.method !== expectedMethod) {
    sendJson(res, 405, { error: "method_not_allowed" }, { allow: expectedMethod });
    return;
  }
  if (!hasAllowedCsrfOrigin(req)) {
    sendJson(res, 403, { error: "registration_csrf_origin_rejected" });
    return;
  }
  if (!hasInstallationClaim(req)) {
    sendJson(res, 403, { error: "installation_claim_required" });
    return;
  }

  const bearer = bearerToken(req);
  const apiKey = currentApiKey();
  if (!bearer) {
    sendJson(res, 401, { error: "bearer_token_required" });
    return;
  }
  if (!apiKey) {
    sendJson(res, 409, { error: "installation_not_registered" });
    return;
  }

  const body = await readBody(req, registrationBodyLimit);
  if (!firstHeader(req.headers["content-type"]).toLowerCase().startsWith("application/json")) {
    sendJson(res, 415, { error: "registration_requires_json" });
    return;
  }

  await serializeRegistrationMutation(async () => {
    await handleRecoveryMutation(
      req,
      res,
      pathname,
      requestTarget,
      body,
      bearer,
      apiKey,
    );
  });
}

async function handleRecoveryMutation(
  req,
  res,
  pathname,
  requestTarget,
  body,
  bearer,
  apiKey,
) {
  const requestBody = parseJsonBody(body);
  const phase = currentPhase();
  if (pathname.endsWith("/start")) {
    if (phase !== "ACTIVE") {
      sendJson(res, 409, { error: "recovery_state_conflict" });
      return;
    }
  } else if (pathname.endsWith("/verify")) {
    if (phase !== "RECOVERY_PENDING" || isExpired(registrationState?.expiresAt)) {
      sendJson(res, 409, { error: "recovery_state_conflict" });
      return;
    }
    requireRegistrationId(requestBody, registrationState.recoveryRegistrationId);
  } else if (pathname.endsWith("/activate")) {
    if (phase !== "RECOVERY_VERIFIED" || isExpired(registrationState?.expiresAt)) {
      sendJson(res, 409, { error: "recovery_state_conflict" });
      return;
    }
    requireRegistrationId(requestBody, registrationState.recoveryRegistrationId);
  }

  const upstreamBody = pathname.endsWith("/activate")
    ? Buffer.from(JSON.stringify({
        ...requestBody,
        activationKey: recoverActivationKey(registrationState.protectedActivationKey),
      }))
    : body;
  const upstream = await upstreamRequest(
    req,
    requestTarget,
    upstreamBody,
    bearer,
    apiKey,
  );
  const responseBody = await upstreamJson(upstream);
  if (!upstream.ok) {
    sendJson(res, upstream.status, safeRegistrationError(responseBody));
    return;
  }

  if (pathname.endsWith("/start")) {
    const response = safeRegistrationResponse(pathname, responseBody);
    if (!response.registrationId) {
      throw Object.assign(new Error("invalid_registration_response"), { status: 502 });
    }
    await persistRegistrationState({
      ...registrationState,
      version: 2,
      phase: "RECOVERY_PENDING",
      recoveryRegistrationId: response.registrationId,
      recoveryStartedAt: new Date().toISOString(),
      expiresAt: expiresAt(response.expiresInSeconds),
    });
    sendJson(res, upstream.status, response);
    return;
  }

  if (pathname.endsWith("/verify")) {
    const response = safeRegistrationResponse(pathname, responseBody);
    if (!response.verified || !response.activationKey) {
      throw Object.assign(new Error("invalid_registration_response"), { status: 502 });
    }
    await persistRegistrationState({
      ...registrationState,
      version: 2,
      phase: "RECOVERY_VERIFIED",
      recoveryVerifiedAt: new Date().toISOString(),
      expiresAt: expiresAt(responseBody.expiresInSeconds),
      protectedActivationKey: protectActivationKey(response.activationKey),
    });
    sendJson(res, upstream.status, { verified: true });
    return;
  }

  const installation = await persistActivation(responseBody, true);
  sendJson(res, 200, {
    registered: true,
    recovered: true,
    ...(installation ? { installation } : {}),
  });
}

function copyResponseHeaders(upstream) {
  const headers = {};
  const blocked = new Set([
    "connection",
    "content-length",
    "keep-alive",
    "proxy-authenticate",
    "proxy-authorization",
    "set-cookie",
    "te",
    "trailer",
    "transfer-encoding",
    "upgrade",
  ]);
  upstream.headers.forEach((value, name) => {
    if (!blocked.has(name.toLowerCase())) {
      headers[name] = value;
    }
  });
  headers["cache-control"] ||= "no-store";
  headers["x-content-type-options"] = "nosniff";
  return headers;
}

async function handlePlatform(req, res, pathname, requestTarget) {
  const method = req.method || "GET";
  if (!allowedPlatformRequest(pathname, method)) {
    sendJson(res, 404, { error: "route_not_allowed" });
    return;
  }

  const apiKey = currentApiKey();
  if (!apiKey) {
    sendJson(res, 423, { error: "installation_registration_required" });
    return;
  }

  // Socket.IO completes user authentication inside its protocol handshake.
  const bearer = pathname.startsWith("/socket.io/") ? "" : bearerToken(req);
  if (!pathname.startsWith("/socket.io/") && !bearer) {
    sendJson(res, 401, { error: "bearer_token_required" });
    return;
  }

  const body = await readBody(req, platformBodyLimit);
  const upstream = await upstreamRequest(req, requestTarget, body, bearer, apiKey);
  res.writeHead(upstream.status, copyResponseHeaders(upstream));
  if (!upstream.body) {
    res.end();
    return;
  }
  Readable.fromWeb(upstream.body).pipe(res);
}

http.createServer(async (req, res) => {
  try {
    const requestTarget = req.url || "/";
    if (!requestTarget.startsWith("/") || requestTarget.startsWith("//")) {
      sendJson(res, 400, { error: "invalid_request_target" });
      return;
    }
    const requestUrl = new URL(requestTarget, "http://local.everyarrow");
    if (registrationRoutes.has(requestUrl.pathname)) {
      await handleRegistration(req, res, requestUrl.pathname, requestTarget);
      return;
    }
    if (recoveryRoutes.has(requestUrl.pathname)) {
      await handleRecovery(req, res, requestUrl.pathname, requestTarget);
      return;
    }
    await handlePlatform(req, res, requestUrl.pathname, requestTarget);
  } catch (error) {
    const status = Number(error.status) || 502;
    const publicError = status < 500 ? error.message : "cloud_proxy_error";
    console.error("cloud-api-proxy: request failed:", error.name || "Error");
    if (!res.headersSent) {
      sendJson(res, status, { error: publicError });
    } else {
      res.destroy();
    }
  }
}).listen(listenPort, "0.0.0.0", () => {
  console.log("cloud-api-proxy: listening on " + listenPort + " -> " + backend.origin);
});
`;
}

function consoleRuntimeConfig(a) {
  const cloudMode = a.mode === "cloud";
  const config = {
    VITE_BACKEND_SERVICES_URI: "",
    VITE_CONSOLE_ID: PLATFORM_CONSOLE_ID,
    VITE_QUERY_PATH: "/ea-console/query",
    VITE_EVENT_PATH: "/ea-console/event",
    VITE_KEYCLOAK_CLIENT_ID: a.keycloakClientId,
    VITE_KEYCLOAK_REALM: a.keycloakRealm,
    VITE_KEYCLOAK_URL: cloudMode
      ? a.cloudKeycloakUrl
      : `http://localhost:${a.keycloakPort}`,
    VITE_SOCKET_URI: "",
    VITE_SOCKET_SERVER_PATH: "/ws/",
    VITE_BACKEND_LAMBDA_API_KEY: "",
    VITE_BACKEND_LAMBDA_INSTANCE_ID: "",
    VITE_BACKEND_LAMBDA_URI: "",
    VITE_CONSOLE_AUTH_MODE: "oidc",
    VITE_DEMO_DISABLE_MFA: !a.enableMfa ? "true" : "false",
    VITE_DEMO_USER_ID: "",
    VITE_DEMO_CUSTOMER_ID: "",
    VITE_DEMO_AUTH_PROVIDER_ID: "",
    VITE_DEMO_EMAIL: "",
    VITE_DEMO_FOUNDRY_BYPASS: "false",
    VITE_DEMO_FOUNDRY_API_KEY: "",
    VITE_ENABLE_DEBUG: "true",
    VITE_STRIPE_PUBLISHABLE_KEY: "",
    VITE_REGISTRATION_REQUIRED: cloudMode ? "true" : "false",
    VITE_REGISTRATION_PATH: "/ea-registration",
  };

  return `// Generated by create-everyarrow. Do not put secret API keys in this browser-visible file.
window.__RUNTIME_CONFIG__ = ${JSON.stringify(config, null, 2)};
`;
}

function bootstrapSettingsSql(a) {
  return `-- Generated by create-everyarrow. Safe to regenerate for local installs.
ALTER DATABASE "${a.dbName}" SET everyarrow.bootstrap.owner_email TO '${sqlString(a.adminEmail)}';
ALTER DATABASE "${a.dbName}" SET everyarrow.bootstrap.owner_subject TO '${sqlString(a.adminSubject)}';
ALTER DATABASE "${a.dbName}" SET everyarrow.bootstrap.owner_name TO 'Installation Owner';
ALTER DATABASE "${a.dbName}" SET everyarrow.bootstrap.service_worker_api_key_hash TO '${a.serviceApiKeyHash}';
ALTER DATABASE "${a.dbName}" SET everyarrow.bootstrap.service_worker_key_prefix TO '${a.serviceApiKey.slice(0, 10)}';
`;
}

function databaseAccessBootstrapScript() {
  return `#!/usr/bin/env bash
set -euo pipefail

POLICY_FILE=/opt/everyarrow/30_everyarrow_privileges.sql
RUNTIME_PASSWORD=\${EVERYARROW_DB_RUNTIME_PASSWORD:?EVERYARROW_DB_RUNTIME_PASSWORD is required}
DEMO_PASSWORD=\${EVERYARROW_DB_DEMO_PASSWORD:?EVERYARROW_DB_DEMO_PASSWORD is required}

psql -v ON_ERROR_STOP=1 --file "$POLICY_FILE"

psql -v ON_ERROR_STOP=1 \\
  -v runtime_password="$RUNTIME_PASSWORD" \\
  -v demo_password="$DEMO_PASSWORD" <<'SQL'
ALTER ROLE ${DATABASE_ROLES.runtime} LOGIN PASSWORD :'runtime_password';
ALTER ROLE ${DATABASE_ROLES.demo} LOGIN PASSWORD :'demo_password';
SQL

echo "EveryArrow database ownership and runtime privileges are ready."
`;
}

function localPerchEnvironmentSql() {
  return `-- Guarantee the local Perch runtime environment after canonical/custom seeds.
INSERT INTO perch.environment (id, name)
SELECT 1, 'local'
WHERE NOT EXISTS (
    SELECT 1
    FROM perch.environment
    WHERE id = 1
);

UPDATE perch.environment
SET name = 'local'
WHERE id = 1
  AND lower(trim(coalesce(name, ''))) <> 'local';
`;
}

function localApiKeySql(a) {
  return `-- Generated local-only installation owner API key for doctor and beginner smoke tests.
DO $$
DECLARE
    v_owner_principal_id uuid := '${INSTALLATION_OWNER_PRINCIPAL_ID}'::uuid;
    v_customer_id uuid := '${PLATFORM_CUSTOMER_ID}'::uuid;
    v_credential_id uuid := '0e0fbb1d-30bd-458e-a808-2bb69cb3e502'::uuid;
BEGIN
    IF EXISTS (
        SELECT 1
        FROM app_security.principal
        WHERE id = v_owner_principal_id
          AND is_active_row
    ) THEN
        INSERT INTO app_security.principal_credential (
            id, principal_id, credential_type, credential_provider, credential_subject,
            name, key_prefix, key_hash, customer_id, created_at, updated_at,
            created_by_id, last_updated_by_id, is_active_row, source_reference
        )
        VALUES (
            v_credential_id, v_owner_principal_id, 'api_key', 'create-everyarrow.local',
            'local-owner-api-key', 'Local Installation Owner API Key',
            '${sqlString(a.adminApiKey.slice(0, 10))}', '${a.adminApiKeyHash}',
            v_customer_id, now(), now(), v_owner_principal_id, v_owner_principal_id,
            true, 'create-everyarrow:local-owner-api-key'
        )
        ON CONFLICT (id) DO UPDATE
        SET principal_id = EXCLUDED.principal_id,
            name = EXCLUDED.name,
            key_prefix = EXCLUDED.key_prefix,
            key_hash = EXCLUDED.key_hash,
            customer_id = EXCLUDED.customer_id,
            updated_at = now(),
            last_updated_by_id = EXCLUDED.last_updated_by_id,
            is_active_row = true;
    ELSE
        RAISE NOTICE 'Local owner API key was not seeded because the installation owner principal was not found.';
    END IF;
END $$;
`;
}

function localDemoDatabasesScript(a) {
  const ADVENTUREWORKS_MANIFEST = loadAdventureWorksManifest();
  return `#!/usr/bin/env bash
set -euo pipefail

create_database() {
  local database="$1"
  if [[ "$(psql --username "$POSTGRES_USER" --dbname postgres --tuples-only --no-align \\
      --command "SELECT 1 FROM pg_database WHERE datname = '$database'")" != "1" ]]; then
    createdb --username "$POSTGRES_USER" "$database"
  fi
}

create_database "${LOCAL_DEMO_SOURCE_DB}"
create_database "${LOCAL_DEMO_TARGET_DB}"

adventureworks_seed="/docker-entrypoint-initdb.d/${ADVENTUREWORKS_INITDB_SEED_FILE}"
if [[ ! -r "$adventureworks_seed" ]]; then
  echo "AdventureWorks release seed is missing: $adventureworks_seed" >&2
  exit 1
fi

gunzip -c "$adventureworks_seed" \
  | psql --username "$POSTGRES_USER" --dbname "${LOCAL_DEMO_SOURCE_DB}" --set ON_ERROR_STOP=1

actual_table_count="$(psql --username "$POSTGRES_USER" --dbname "${LOCAL_DEMO_SOURCE_DB}" --tuples-only --no-align \
  --command "SELECT count(*) FROM pg_catalog.pg_tables WHERE schemaname IN ('humanresources','person','production','purchasing','sales')")"
actual_row_count=0
while IFS= read -r qualified_table; do
  table_row_count="$(psql --username "$POSTGRES_USER" --dbname "${LOCAL_DEMO_SOURCE_DB}" --tuples-only --no-align \
    --command "SELECT count(*) FROM $qualified_table")"
  actual_row_count=$((actual_row_count + table_row_count))
done < <(psql --username "$POSTGRES_USER" --dbname "${LOCAL_DEMO_SOURCE_DB}" --tuples-only --no-align \
  --command "SELECT format('%I.%I', schemaname, tablename) FROM pg_catalog.pg_tables WHERE schemaname IN ('humanresources','person','production','purchasing','sales') ORDER BY 1")

if [[ "$actual_table_count" != "${ADVENTUREWORKS_MANIFEST.expected.tableCount}" ]]; then
  echo "AdventureWorks table-count validation failed: expected ${ADVENTUREWORKS_MANIFEST.expected.tableCount}, got $actual_table_count" >&2
  exit 1
fi
if [[ "$actual_row_count" != "${ADVENTUREWORKS_MANIFEST.expected.rowCount}" ]]; then
  echo "AdventureWorks row-count validation failed: expected ${ADVENTUREWORKS_MANIFEST.expected.rowCount}, got $actual_row_count" >&2
  exit 1
fi

psql --username "$POSTGRES_USER" --dbname postgres --set ON_ERROR_STOP=1 <<'SQL'
REVOKE CONNECT ON DATABASE ${LOCAL_DEMO_SOURCE_DB} FROM PUBLIC;
REVOKE CONNECT ON DATABASE ${LOCAL_DEMO_TARGET_DB} FROM PUBLIC;
GRANT CONNECT ON DATABASE ${LOCAL_DEMO_SOURCE_DB} TO ${DATABASE_ROLES.demo};
GRANT CONNECT, CREATE ON DATABASE ${LOCAL_DEMO_TARGET_DB} TO ${DATABASE_ROLES.demo};
SQL

psql --username "$POSTGRES_USER" --dbname "${LOCAL_DEMO_SOURCE_DB}" --set ON_ERROR_STOP=1 <<'SQL'
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA humanresources, person, production, purchasing, sales TO ${DATABASE_ROLES.demo};
GRANT SELECT, INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON ALL TABLES IN SCHEMA humanresources, person, production, purchasing, sales TO ${DATABASE_ROLES.demo};
GRANT USAGE, SELECT, UPDATE ON ALL SEQUENCES IN SCHEMA humanresources, person, production, purchasing, sales TO ${DATABASE_ROLES.demo};
ALTER DEFAULT PRIVILEGES IN SCHEMA humanresources, person, production, purchasing, sales
    GRANT SELECT, INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLES TO ${DATABASE_ROLES.demo};
ALTER DEFAULT PRIVILEGES IN SCHEMA humanresources, person, production, purchasing, sales
    GRANT USAGE, SELECT, UPDATE ON SEQUENCES TO ${DATABASE_ROLES.demo};
DO $$
DECLARE
    identity_column record;
BEGIN
    FOR identity_column IN
        SELECT
            table_namespace.nspname AS table_schema,
            table_class.relname AS table_name,
            table_attribute.attname AS column_name,
            pg_get_serial_sequence(
                format('%I.%I', table_namespace.nspname, table_class.relname),
                table_attribute.attname
            ) AS sequence_name
        FROM pg_class table_class
        JOIN pg_namespace table_namespace ON table_namespace.oid = table_class.relnamespace
        JOIN pg_attribute table_attribute ON table_attribute.attrelid = table_class.oid
        JOIN pg_attrdef column_default
          ON column_default.adrelid = table_class.oid
         AND column_default.adnum = table_attribute.attnum
        WHERE table_class.relkind = 'r'
          AND table_namespace.nspname IN ('humanresources', 'person', 'production', 'purchasing', 'sales')
          AND pg_get_expr(column_default.adbin, column_default.adrelid) LIKE 'nextval(%'
    LOOP
        EXECUTE format(
            'SELECT setval(%L::regclass, COALESCE(MAX(%I), 1), COUNT(*) > 0) FROM %I.%I',
            identity_column.sequence_name,
            identity_column.column_name,
            identity_column.table_schema,
            identity_column.table_name
        );
    END LOOP;
END
$$;
SQL

psql --username "$POSTGRES_USER" --dbname "${LOCAL_DEMO_TARGET_DB}" --set ON_ERROR_STOP=1 <<'SQL'
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA public TO ${DATABASE_ROLES.demo};
SQL

psql --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" --set ON_ERROR_STOP=1 <<'SQL'
INSERT INTO connector.customer_server (
    id, created_at, updated_at, customer_id, connection_properties,
    supported_server_id, name
)
VALUES
(
    ${LOCAL_DEMO_SOURCE_CONNECTION_ID}, now(), now(), '${PLATFORM_CUSTOMER_ID}'::uuid,
    jsonb_build_object(
        'type', 'Database',
        'host', 'postgres',
        'port', '5432',
        'user', '${sqlString(a.dbDemoUser)}',
        'password', '${sqlString(a.dbDemoPassword)}',
        'database', '${LOCAL_DEMO_SOURCE_DB}',
        'encrypted', false,
        'databaseType', 'PostgreSQLServer'
    ),
    22,
    'AdventureWorks PostgreSQL Source'
),
(
    ${LOCAL_DEMO_TARGET_CONNECTION_ID}, now(), now(), '${PLATFORM_CUSTOMER_ID}'::uuid,
    jsonb_build_object(
        'type', 'Database',
        'host', 'postgres',
        'port', '5432',
        'user', '${sqlString(a.dbDemoUser)}',
        'password', '${sqlString(a.dbDemoPassword)}',
        'database', '${LOCAL_DEMO_TARGET_DB}',
        'encrypted', false,
        'databaseType', 'PostgreSQLServer'
    ),
    22,
    'Demo PostgreSQL Clean Target'
),
(
    ${LOCAL_DEMO_S3_CONNECTION_ID}, now(), now(), '${PLATFORM_CUSTOMER_ID}'::uuid,
    jsonb_build_object(
        's3Region', '${sqlString(a.awsRegion)}',
        'bucket', '${sqlString(a.demoS3Bucket)}',
        's3Prefix', '${sqlString(a.demoS3Prefix)}'
    ),
    19,
    'AdventureWorks S3 Stage'
),
(
    ${LOCAL_DEMO_BIGQUERY_CONNECTION_ID}, now(), now(), '${PLATFORM_CUSTOMER_ID}'::uuid,
    jsonb_build_object(
        'project', '${sqlString(a.demoBigQueryProject)}'
    ),
    8,
    'AdventureWorks BigQuery Target'
)
ON CONFLICT (id) DO UPDATE
SET updated_at = now(),
    customer_id = EXCLUDED.customer_id,
    connection_properties = EXCLUDED.connection_properties,
    supported_server_id = EXCLUDED.supported_server_id,
    name = EXCLUDED.name;

WITH default_project AS (
    SELECT (
        event_manager.project_resolve_default(
            json_build_object('customer_id', '${PLATFORM_CUSTOMER_ID}'::uuid)
        )->>'id'
    )::uuid AS id
), demo_connections AS (
    SELECT id
    FROM connector.customer_server
    WHERE id IN (
        ${LOCAL_DEMO_SOURCE_CONNECTION_ID},
        ${LOCAL_DEMO_TARGET_CONNECTION_ID},
        ${LOCAL_DEMO_S3_CONNECTION_ID},
        ${LOCAL_DEMO_BIGQUERY_CONNECTION_ID}
    )
      AND customer_id = '${PLATFORM_CUSTOMER_ID}'::uuid
)
INSERT INTO event_manager.project_connection (
    project_id,
    customer_server_id,
    status,
    provenance,
    associated_by_principal_id,
    created_at,
    updated_at
)
SELECT
    default_project.id,
    demo_connections.id,
    'ACTIVE',
    'REUSED',
    '${INSTALLATION_OWNER_PRINCIPAL_ID}'::uuid,
    now(),
    now()
FROM default_project
CROSS JOIN demo_connections
ON CONFLICT (project_id, customer_server_id) WHERE status = 'ACTIVE'
DO UPDATE SET
    updated_at = now(),
    associated_by_principal_id = EXCLUDED.associated_by_principal_id;

SQL
`;
}

function eventManagerEnv(a) {
  return `EVERYARROW_INFRASTRUCTURE_MODE=${a.mode}
EVERYARROW_PLATFORM_API_KEY=${a.platformApiKey}
EA_EVENT_MANAGER_MODE=database
SECRET_KEY=${a.connectionEncryptionKey}
FOUNDRY_CONSOLE_ID=${PLATFORM_CONSOLE_ID}

AWS_PROFILE=${a.awsProfile || ""}
AWS_REGION=${a.awsRegion || DEFAULTS.awsRegion}
AWS_ACCESS_KEY_ID=${a.awsAccessKeyId || ""}
AWS_SECRET_ACCESS_KEY=${a.awsSecretAccessKey || ""}
AWS_SESSION_TOKEN=${a.awsSessionToken || ""}
AWS_CREDENTIAL_EXPIRATION=${a.awsCredentialExpiration || ""}
AWS_S3_BUCKET=${a.awsS3Bucket || ""}
S3_BUCKET_NAME=${a.awsS3Bucket || ""}
SWARM_AMQ_HOST=${a.swarmAmqHost || ""}
SWARM_RUNNER_PROVIDER=${a.swarmRunnerProvider}
SWARM_EC2_AMI_ID=${a.swarmEc2AmiId || ""}
SWARM_EC2_INSTANCE_TYPE=${a.swarmEc2InstanceType || DEFAULTS.swarmEc2InstanceType}
SWARM_EC2_SECURITY_GROUP=${a.swarmEc2SecurityGroup || ""}
SWARM_EC2_IAM_ROLE=${a.swarmEc2IamRole || ""}
SWARM_EC2_KEY_NAME=${a.swarmEc2KeyName || ""}
SWARM_EC2_SUBNET_ID=${a.swarmEc2SubnetId || ""}
SWARM_EC2_VOLUME_SIZE=${a.swarmEc2VolumeSize || DEFAULTS.swarmEc2VolumeSize}
SWARM_RUNNER_QUEUE=${a.swarmRunnerQueue || DEFAULTS.swarmRunnerQueue}
SWARM_CONTROLLER_QUEUE=swarm.controller.commands
SWARM_DOCKER_RUNNER_ID=${a.dockerRunner ? a.dockerRunnerId : ""}
SWARM_MAX_CONCURRENT_RUNNERS=${a.swarmMaxConcurrentRunners}
EFS_MOUNT_PATH=${a.efsMountPath || DEFAULTS.efsMountPath}
EFS_FILE_SYSTEM_ID=${a.efsFileSystemId || ""}
EFS_ACCESS_POINT_ID=${a.efsAccessPointId || ""}
DB_HOST=postgres
DB_PORT=5432
DB_NAME=${a.dbName}
DB_USERNAME=${a.dbRuntimeUser}
DB_PASSWORD=${a.dbRuntimePassword}
DB_SSL=false
EA_SECURITY_DB_NAME=${a.dbName}

SECURITY.SERVICE_PREFIX=security.access_control
PERCH.SERVICE_PREFIX=perch.telemetry
SWARM.SERVICE_PREFIX=dittoe_swarm.pipeline
CONSOLE.SERVICE_PREFIX=everyarrow.console
EVENT_MANAGER.SERVICE_PREFIX=event_manager.api
CONNECTOR.SERVICE_PREFIX=connector
PIPELINE.SERVICE_PREFIX=dittoe_swarm.pipeline

EA_PERCH_RUNTIME_ENV=local
EA_LOCAL_DEV_SKIP_PLATFORM_HEALTHCHECKS=${a.mode === "cloud" ? "false" : "true"}
EA_ALLOW_PLAINTEXT_DB=true
DB_SSL_MODE=allow
JMS_BROKER_URL=tcp://artemis:61616
JMS_USERNAME=${a.artemisUser}
JMS_PASSWORD=${a.artemisPassword}
JMS_TOPIC_NAME=pipeline-topic

TOKEN_ISSUER=http://localhost:${a.keycloakPort}/realms/${a.keycloakRealm}
TOKEN_ISSUER_URL=http://keycloak:8080/realms/${a.keycloakRealm}/protocol/openid-connect/certs
TOKEN_AUDIENCE=${a.keycloakClientId}
KEYCLOAK_CLIENT_ID=${a.keycloakClientId}
KEYCLOAK_SERVER_URL=http://keycloak:8080
KEYCLOAK_TARGET_REALM=${a.keycloakRealm}

CONSOLE_ID=${PLATFORM_CONSOLE_ID}
EVENT_MANAGER_CONSOLE_ID=${PLATFORM_CONSOLE_ID}
SECURITY_CONSOLE_ID=${PLATFORM_CONSOLE_ID}
PERCH_CONSOLE_ID=${PLATFORM_CONSOLE_ID}
SERVICE_CONSOLE_ID=${PLATFORM_CONSOLE_ID}
EA_EVENT_MANAGER_SERVICE_CONSOLE_ID=${PLATFORM_CONSOLE_ID}

EVERYARROW_WORKSPACE_DIR=/workspace
DITTOE_ALLOWED_FILE_ROOTS=/workspace
DITTOE_TEMP_DIR=/workspace/.tmp
`;
}

function dockerRunnerConfig(a) {
  return `${JSON.stringify({
    provider: "DOCKER",
    runnerId: a.dockerRunnerId,
    idleMinutes: 0,
    runnerWorkingDirectory: "/workspace/.tmp/dittoe-runner",
    // dittoe-runner appends /event when sending instrumentation events.
    instrumentationUri: "http://event-manager:8080/ea-console",
    metadataRepositoryUri: "http://event-manager:8080/ea-console/query",
    pipelineThreads: 4,
    logStreamInterval: 1000,
    ...DITTOE_RUNNER_EXECUTION_POLICY,
    db: {
      username: a.dbRuntimeUser,
      password: a.dbRuntimePassword,
      serverName: "postgres",
      portNumber: 5432,
      databaseName: a.dbName,
      secretKey: "local",
    },
    amq: {
      brokerUrl: "tcp://artemis:61616",
      queueName: a.dockerRunnerId,
      statusQueueName: "swarm.controller.commands",
      userName: a.artemisUser,
      password: a.artemisPassword,
      topicName: "pipeline-topic",
    },
    dittoeSwarmTempDirectory: "/workspace/.tmp",
    consoleSocketAddress: "event-manager",
  }, null, 2)}\n`;
}

const DITTOE_RUNNER_EXECUTION_POLICY = Object.freeze({
  pipelineExecutionDeadlineSeconds: 3600,
  shutdownGraceSeconds: 300,
  shutdownTerminationWaitSeconds: 15,
  processForcedTerminationWaitSeconds: 15,
  processStreamJoinWaitSeconds: 5,
  diagnosticTailCharacters: 32768,
  runnerArtifactRetentionDays: 7,
  runnerArtifactRetentionCount: 20,
});

function runnerDeploymentShutdownAllowanceSeconds(policy = DITTOE_RUNNER_EXECUTION_POLICY) {
  const boundedProcessCleanup = Math.max(
    policy.shutdownTerminationWaitSeconds,
    2 * policy.processStreamJoinWaitSeconds,
  );
  return policy.shutdownGraceSeconds
    + policy.shutdownTerminationWaitSeconds
    + policy.processForcedTerminationWaitSeconds
    + boundedProcessCleanup
    + (2 * policy.shutdownTerminationWaitSeconds)
    + 5;
}

function keycloakBootstrapScript() {
  return `#!/usr/bin/env bash
set -euo pipefail

KC=/opt/keycloak/bin/kcadm.sh
BASE_URL=\${KEYCLOAK_BASE_URL:-http://keycloak:8080}
REALM=\${KEYCLOAK_REALM:-everyarrow}
CLIENT_ID=\${KEYCLOAK_CLIENT_ID:-everyarrow-console}
LOGIN_THEME=\${KEYCLOAK_LOGIN_THEME:-${KEYCLOAK_THEME_NAME}}
OWNER_EMAIL=\${EVERYARROW_OWNER_EMAIL:?EVERYARROW_OWNER_EMAIL is required}
OWNER_PASSWORD=\${EVERYARROW_OWNER_PASSWORD:?EVERYARROW_OWNER_PASSWORD is required}
CONSOLE_URL=\${CONSOLE_PUBLIC_URL:-http://localhost:3000}
BOOTSTRAP_MARKER=/runtime/keycloak-bootstrap-complete
OWNER_SUBJECT_FILE=/runtime/owner-subject

realm_is_available() {
  local authority host port status
  authority=\${BASE_URL#*://}
  authority=\${authority%%/*}
  host=\${authority%%:*}
  port=\${authority##*:}
  if [[ "$authority" == "$host" ]]; then
    port=80
  fi

  exec 3<>"/dev/tcp/$host/$port" || return 1
  printf 'GET /realms/%s/.well-known/openid-configuration HTTP/1.1\\r\\nHost: %s\\r\\nConnection: close\\r\\n\\r\\n' "$REALM" "$host" >&3
  IFS= read -r status <&3 || true
  exec 3<&-
  exec 3>&-
  [[ "$status" == *" 200 "* ]]
}

if [[ -s "$BOOTSTRAP_MARKER" ]]; then
  if [[ -s "$OWNER_SUBJECT_FILE" ]] && realm_is_available; then
    echo "Keycloak realm '$REALM' was already bootstrapped."
    exit 0
  fi
  echo "Discarding stale Keycloak bootstrap state because realm '$REALM' is unavailable."
  rm -f "$BOOTSTRAP_MARKER" "$OWNER_SUBJECT_FILE"
fi

echo "Waiting for Keycloak admin API at $BASE_URL ..."
login_log=/tmp/keycloak-admin-login.log
for attempt in $(seq 1 60); do
  if $KC config credentials --server "$BASE_URL" --realm master --user "$KEYCLOAK_ADMIN" --password "$KEYCLOAK_ADMIN_PASSWORD" >"$login_log" 2>&1; then
    echo "Connected to Keycloak admin API."
    break
  fi

  if [ "$attempt" -eq 60 ]; then
    echo "Keycloak admin API did not become ready after $((attempt * 2)) seconds." >&2
    cat "$login_log" >&2 || true
    exit 1
  fi

  echo "Keycloak is not ready yet ($attempt/60); retrying..."
  sleep 2
done

BOOTSTRAP_ADMIN_ID=$($KC get users -r master -q username="$KEYCLOAK_ADMIN" --fields id --format csv --noquotes | tail -n 1)
if [[ -z "$BOOTSTRAP_ADMIN_ID" ]]; then
  echo "Temporary Keycloak bootstrap administrator was not found." >&2
  exit 1
fi

if ! $KC get realms/"$REALM" >/dev/null 2>&1; then
  $KC create realms \\
    -s realm="$REALM" \\
    -s enabled=true \\
    -s registrationAllowed=false \\
    -s resetPasswordAllowed=true \\
    -s bruteForceProtected=true
fi

${keycloakRealmThemeScript()}

if ! $KC get clients -r "$REALM" -q clientId="$CLIENT_ID" | grep -q '"clientId"'; then
  $KC create clients -r "$REALM" \\
    -s clientId="$CLIENT_ID" \\
    -s publicClient=true \\
    -s standardFlowEnabled=true
fi

CLIENT_UUID=$($KC get clients -r "$REALM" -q clientId="$CLIENT_ID" --fields id --format csv --noquotes | tail -n 1)
if [[ -z "$CLIENT_UUID" ]]; then
  echo "EveryArrow Keycloak client was not found after bootstrap." >&2
  exit 1
fi

$KC update clients/"$CLIENT_UUID" -r "$REALM" \\
  -s publicClient=true \\
  -s standardFlowEnabled=true \\
  -s directAccessGrantsEnabled=false \\
  -s implicitFlowEnabled=false \\
  -s serviceAccountsEnabled=false \\
  -s 'redirectUris=["'"$CONSOLE_URL"'/*","http://localhost:3000/*"]' \\
  -s 'webOrigins=["'"$CONSOLE_URL"'","http://localhost:3000"]'

if ! $KC get users -r "$REALM" -q email="$OWNER_EMAIL" | grep -q '"email"'; then
  $KC create users -r "$REALM" \\
    -s username="$OWNER_EMAIL" \\
    -s email="$OWNER_EMAIL" \\
    -s firstName=Installation \\
    -s lastName=Owner \\
    -s enabled=true \\
    -s emailVerified=true
fi

USER_ID=$($KC get users -r "$REALM" -q email="$OWNER_EMAIL" --fields id --format csv --noquotes | tail -n 1)
if [[ "\${EVERYARROW_ENABLE_MFA:-false}" == "true" ]]; then
  $KC update authentication/required-actions/CONFIGURE_TOTP -r "$REALM" \\
    -s enabled=true \\
    -s defaultAction=true
  REQUIRED_ACTIONS='["UPDATE_PASSWORD","CONFIGURE_TOTP"]'
else
  $KC update authentication/required-actions/CONFIGURE_TOTP -r "$REALM" \\
    -s enabled=false \\
    -s defaultAction=false
  REQUIRED_ACTIONS='["UPDATE_PASSWORD"]'
fi

$KC update users/"$USER_ID" -r "$REALM" \\
  -s firstName=Installation \\
  -s lastName=Owner \\
  -s enabled=true \\
  -s emailVerified=true \\
  -s "requiredActions=$REQUIRED_ACTIONS"
$KC set-password -r "$REALM" --userid "$USER_ID" --new-password "$OWNER_PASSWORD" --temporary=true
printf '%s\\n' "$USER_ID" > "$OWNER_SUBJECT_FILE"

$KC delete users/"$BOOTSTRAP_ADMIN_ID" -r master
printf '%s\\n' "complete" > "$BOOTSTRAP_MARKER"

echo "Keycloak realm '$REALM' is ready for installation owner $OWNER_EMAIL"
`;
}

function keycloakIdentitySyncScript() {
  return `#!/usr/bin/env bash
set -euo pipefail

SUBJECT_FILE=/runtime/owner-subject
OWNER_PRINCIPAL_ID=\${EVERYARROW_OWNER_PRINCIPAL_ID:?EVERYARROW_OWNER_PRINCIPAL_ID is required}

if [[ ! -s "$SUBJECT_FILE" ]]; then
  echo "Keycloak bootstrap did not publish an installation owner subject." >&2
  exit 1
fi

OWNER_SUBJECT=$(tr -d '\\r\\n' < "$SUBJECT_FILE")
if [[ ! "$OWNER_SUBJECT" =~ ^[0-9a-fA-F-]{36}$ ]]; then
  echo "Keycloak bootstrap returned an invalid installation owner subject." >&2
  exit 1
fi

psql -v ON_ERROR_STOP=1 \\
  -v owner_principal_id="$OWNER_PRINCIPAL_ID" \\
  -v owner_subject="$OWNER_SUBJECT" <<'SQL'
UPDATE app_security.principal
SET auth_provider = 'keycloak',
    auth_provider_subject = :'owner_subject',
    updated_at = now()
WHERE id = :'owner_principal_id'::uuid
  AND is_active_row;

UPDATE app_security.principal_identity
SET provider = 'keycloak',
    provider_subject = :'owner_subject',
    updated_at = now(),
    is_active_row = true
WHERE principal_id = :'owner_principal_id'::uuid;
SQL

MATCHED=$(psql -v ON_ERROR_STOP=1 -At \\
  -v owner_principal_id="$OWNER_PRINCIPAL_ID" \\
  -v owner_subject="$OWNER_SUBJECT" <<'SQL'
SELECT count(*)
FROM app_security.principal
WHERE id = :'owner_principal_id'::uuid
  AND auth_provider = 'keycloak'
  AND auth_provider_subject = :'owner_subject'
  AND is_active_row;
SQL
)
if [[ "$MATCHED" != "1" ]]; then
  echo "EveryArrow installation owner identity synchronization failed." >&2
  exit 1
fi

echo "EveryArrow installation owner identity synchronized with Keycloak."
`;
}

function readmeFile(a) {
  return `# ${a.projectName}

This folder was generated by \`create-everyarrow\`.

Infrastructure mode: \`${a.mode}\`
Artifact channel: \`${a.releaseChannel}\`

${a.mode === "cloud" ? "- Opens with registration and contact verification before Keycloak sign-in. Activation stores the installation credential only in a private Docker volume." : a.mode === "aws" ? "- Uses your AWS profile/credentials for cloud infrastructure access." : "- Runs entirely on the local Docker network and does not require AWS credentials."}
${a.mode === "cloud" ? "- Runs a local Console UI and API-key proxy; hosted EveryArrow provides the backend services." : `- Runs local Keycloak, Postgres, Artemis, Event Manager, Console UI${a.dockerRunner ? `, and a ${a.dockerRunnerPoolSize}-container DITTOE runner pool` : ", with DITTOE runners provisioned on EC2"}.`}
${a.mode === "cloud" ? "" : "- Builds the canonical EveryArrow login theme into the local Keycloak image and selects it for the generated realm."}

The installer downloaded the private Console release${a.mode === "cloud" ? "" : " and selected plugin JAR releases"} during generation. Their release tags, asset names, destinations, and verified SHA-256 values are recorded in \`docker/artifact-manifest.json\`. GitHub tokens are used only while generating this folder and are not written into it.

## Start

\`\`\`bash
docker compose up --build
\`\`\`

Console: http://localhost:${a.consolePort}
${a.mode === "cloud" ? `Cloud backend: ${a.cloudBackendUri}` : `Keycloak login: http://localhost:${a.keycloakPort}
Event Manager health: http://localhost:${a.eventManagerPort}/health`}

${a.mode === "cloud" ? `Registration:

- Open the Console and register the initial customer owner.
- Enter the installation claim secret stored in \`.env\` as \`EVERYARROW_REGISTRATION_CLAIM_SECRET\`.
- Verify the selected email address or phone number.
- Activate the installation, then continue to hosted Keycloak sign-in.
- The browser-visible runtime config and generated \`.env\` do not contain the activated platform credential.
` : `Installation owner login:

- Email: \`${a.adminEmail}\`
- Temporary password: stored in \`.env\` as \`EVERYARROW_OWNER_PASSWORD\`
- First sign-in requires a new password and TOTP enrollment.
- The temporary Keycloak master administrator is removed after bootstrap.

Local demo data:

- AdventureWorks source: \`${LOCAL_DEMO_SOURCE_DB}\` (68 tables, 759,240 rows)
- Empty Foundry/DITTOE target: \`${LOCAL_DEMO_TARGET_DB}\`
- Saved connections: \`AdventureWorks PostgreSQL Source\`, \`AdventureWorks S3 Stage\`, \`AdventureWorks BigQuery Target\`, and \`Demo PostgreSQL Clean Target\`
- Perch runtime environment: \`local\` (environment ID \`1\`)

AdventureWorks S3 and BigQuery demo connections:

- Fill the \`EA_CONNECTION_*\` values in \`.env\`. The BigQuery service-account JSON must be supplied as one base64-encoded value.
- Recreate only Event Manager after changing them: \`docker compose up -d --force-recreate event-manager\`.
- The demo database seed creates and associates all three AdventureWorks connections. The demo cloud-session helper binds protected S3 and BigQuery values once through Event Manager; Playwright only verifies the seeded connections.
- The manifest contains environment references only. KMS and an AWS account are not required by EveryArrow itself; AWS credentials are needed only when the S3 connection is used.
`}

## Put Files Here

The host folder \`${a.workspaceDir}/\` is mounted into Docker as \`/workspace\`.
Place CSV, PMD, or other local data files in:

- \`${a.workspaceDir}/data/\`
- \`${a.workspaceDir}/pmd/\`
- \`${a.workspaceDir}/exports/\`

## Validate

\`\`\`bash
npx create-everyarrow doctor .
\`\`\`

If seed assets were not copied during generation, regenerate the installation. The
installer verifies and copies both the EveryArrow platform SQL and the compressed
AdventureWorks release seed before a fresh Postgres volume is created.
`;
}

function seedReadme() {
  return `# DB seed files

The installer copies these files here when it can find them:

1. 00_everyarrow_ddl.sql
2. 10_everyarrow_functions.sql
3. 20_everyarrow_data.sql
4. 30_everyarrow_privileges.sql
5. 40_everyarrow_observability.sql
6. 50_perch_operations_diagnostics.sql
7. 60_perch_toolbar.sql
8. 61_perch_failures_toolbar.sql
9. 70_perch_operations_hierarchy.sql
10. 71_perch_operations_latest_run_order.sql
11. 72_perch_operations_server_query.sql
12. 73_perch_operations_search_and_messages.sql
13. 91-adventureworks_postgresql.sql.gz
14. 91-adventureworks-manifest.json

The generated 00-everyarrow-local-settings.sql file sets local bootstrap values before
the canonical data seed runs. The privilege seed transfers platform ownership to a
non-login role, removes PUBLIC access, and grants constrained runtime identities. The
database-access-bootstrap service reapplies that policy to existing volumes and supplies
the generated role passwords without writing them into SQL. The generated
90-everyarrow-local-demo-databases.sh then restores the checksum-verified AdventureWorks
source, validates all 68 tables and 759,240 rows, creates an empty target database, and
registers their constrained connections. The generated
98-everyarrow-local-perch-environment.sql guarantees Perch environment 1 is named
\`local\`. The generated 99-everyarrow-local-api-key.sql adds the local smoke-test API
key last.
`;
}

function workspaceReadme() {
  return `# EveryArrow workspace

Docker sees this folder as /workspace.

- data/: CSV and other source data files
- pmd/: PMD or model files
- exports/: generated outputs
`;
}

async function doctorCommand(targetArg, flags) {
  const targetDir = path.resolve(process.cwd(), targetArg);
  if (flags.help) {
    console.log("Usage: create-everyarrow doctor [project-dir]");
    return;
  }

  const env = await readEnv(path.join(targetDir, ".env"));
  const checks = [];
  checks.push(checkSync("docker", () => commandOk("docker", ["--version"])));
  checks.push(checkSync("docker compose", () => commandOk("docker", ["compose", "version"])));
  checks.push(await retryCheck(() => checkHttp("console HTTP", `http://localhost:${env.CONSOLE_PORT}/`)));

  if (env.EVERYARROW_MODE === "cloud") {
    checks.push(await retryCheck(() => checkHttpReachable(
      "cloud backend reachable",
      env.EVERYARROW_CLOUD_BACKEND_URI,
    )));
    checks.push(await checkRegistrationStatus(
      "installation registration",
      `http://localhost:${env.CONSOLE_PORT}/ea-registration/status`,
    ));
  } else {
    checks.push(await retryCheck(() => checkPort("event manager port", env.EVENT_MANAGER_PORT)));
    checks.push(await retryCheck(() => checkHttp("keycloak metadata", `http://localhost:${env.KEYCLOAK_PORT}/realms/${env.KEYCLOAK_REALM}/.well-known/openid-configuration`)));
    checks.push(await retryCheck(() => checkHttp("event manager health", `http://localhost:${env.EVENT_MANAGER_PORT}/health`)));
    checks.push(await retryCheck(() => checkApiKeyResolve(
      "installation owner API key resolves",
      `http://localhost:${env.EVENT_MANAGER_PORT}/principal/resolve`,
      env.EVERYARROW_OWNER_API_KEY,
    )));
    checks.push(await retryCheck(() => checkServiceCall(
      "installation owner API key access check",
      `http://localhost:${env.EVENT_MANAGER_PORT}/api-key-access`,
      env.EVERYARROW_OWNER_API_KEY,
      { service_type: "everyarrow.console.get_console", console_id: PLATFORM_CONSOLE_ID },
    )));
  }

  checks.push(await checkWorkspace(targetDir, env.EVERYARROW_WORKSPACE_DIR));

  for (const check of checks) {
    console.log(`${check.ok ? "OK " : "WARN"} ${check.name}${check.detail ? ` - ${check.detail}` : ""}`);
  }

  const failed = checks.filter((check) => !check.ok);
  if (failed.length > 0) {
    process.exitCode = 1;
  }
}

async function checkRegistrationStatus(name, url) {
  return new Promise((resolve) => {
    const request = http.get(url, {
      timeout: 5000,
    }, (response) => {
      let responseBody = "";
      response.setEncoding("utf8");
      response.on("data", (chunk) => {
        responseBody += chunk;
      });
      response.on("end", () => {
        let registered = false;
        try {
          registered = JSON.parse(responseBody).registered === true;
        } catch {
          registered = false;
        }
        const ok =
          response.statusCode >= 200
          && response.statusCode < 300
          && registered;
        resolve({
          name,
          ok,
          detail: registered
            ? `registered (${response.statusCode})`
            : "open the Console to complete registration",
        });
      });
    });
    request.on("timeout", () => {
      request.destroy();
      resolve({ name, ok: false, detail: `${url} timed out` });
    });
    request.on("error", (error) => resolve({ name, ok: false, detail: error.message }));
  });
}

async function retryCheck(fn, attempts = 30, delayMs = 2000) {
  let last = null;
  for (let attempt = 1; attempt <= attempts; attempt += 1) {
    last = await fn();
    if (last.ok) {
      return last;
    }
    if (attempt < attempts) {
      await sleep(delayMs);
    }
  }
  return last;
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

async function composeCommand(command, targetArg, flags) {
  const targetDir = path.resolve(process.cwd(), targetArg);
  if (command === "up" && (flags.fresh || flags.refreshArtifacts)) {
    await refreshReleaseArtifacts(targetDir);
  }
  if (command === "up" && flags.fresh) {
    await refreshFreshInstallSeeds(targetDir);
    runDockerCompose(
      targetDir,
      ["down", "--volumes", "--remove-orphans"],
      "Fresh reset failed",
    );
  }

  const args = ["compose", command === "up" ? "up" : command];
  if (command === "up") {
    args.push("--build", "--force-recreate");
    if (flags.detach) {
      args.push("-d");
    }
  }
  if (command === "logs") {
    args.push("--tail", flags.tail ?? "200");
    if (!flags.noFollow) {
      args.push("-f");
    }
  }
  const result = spawnSync("docker", args, { cwd: targetDir, stdio: "inherit" });
  if (command === "up" && flags.detach && result.status === 0) {
    console.log(
      "EveryArrow is running in the background. Stream service output with "
      + `create-everyarrow logs ${shellQuote(targetDir)}.`,
    );
  }
  process.exit(result.status ?? 1);
}

async function refreshFreshInstallSeeds(targetDir) {
  const env = await readEnv(path.join(targetDir, ".env"));
  if (env.EVERYARROW_MODE === "cloud") {
    console.log("[seeds] Cloud mode has no local PostgreSQL seed files; skipping refresh.");
    return;
  }

  const requiredKeys = [
    "POSTGRES_DB",
    "EVERYARROW_OWNER_EMAIL",
    "EVERYARROW_OWNER_SUBJECT",
    "EA_EVENT_MANAGER_SERVICE_API_KEY",
    "EVERYARROW_OWNER_API_KEY",
    "EVERYARROW_DB_DEMO_USER",
    "EVERYARROW_DB_DEMO_PASSWORD",
  ];
  for (const key of requiredKeys) {
    if (!env[key]) {
      throw new Error(
        `Generated stack .env is missing ${key}; refusing to remove database volumes.`,
      );
    }
  }

  const seedAnswers = {
    dbName: env.POSTGRES_DB,
    adminEmail: env.EVERYARROW_OWNER_EMAIL,
    adminSubject: env.EVERYARROW_OWNER_SUBJECT,
    serviceApiKey: env.EA_EVENT_MANAGER_SERVICE_API_KEY,
    serviceApiKeyHash: sha256(env.EA_EVENT_MANAGER_SERVICE_API_KEY),
    adminApiKey: env.EVERYARROW_OWNER_API_KEY,
    adminApiKeyHash: sha256(env.EVERYARROW_OWNER_API_KEY),
    dbDemoUser: env.EVERYARROW_DB_DEMO_USER,
    dbDemoPassword: env.EVERYARROW_DB_DEMO_PASSWORD,
  };
  const generatedSeeds = [
    {
      path: "00-everyarrow-local-settings.sql",
      content: bootstrapSettingsSql(seedAnswers),
      mode: 0o644,
    },
    {
      path: "90-everyarrow-local-demo-databases.sh",
      content: localDemoDatabasesScript(seedAnswers),
      mode: 0o755,
    },
    {
      path: "98-everyarrow-local-perch-environment.sql",
      content: localPerchEnvironmentSql(),
      mode: 0o644,
    },
    {
      path: "99-everyarrow-local-api-key.sql",
      content: localApiKeySql(seedAnswers),
      mode: 0o644,
    },
  ];
  const initdbDir = path.join(targetDir, "docker", "initdb");
  await fs.mkdir(initdbDir, { recursive: true });
  for (const seed of generatedSeeds) {
    const destination = path.join(initdbDir, seed.path);
    const temporary = `${destination}.refreshing`;
    await fs.writeFile(temporary, seed.content, { mode: seed.mode });
    await fs.rename(temporary, destination);
    await fs.chmod(destination, seed.mode);
  }

  const copiedSeeds = await copyPostgresSeedSql({
    targetDir,
    sourceCandidates: [path.join(PACKAGE_ROOT, "seed-sql")],
  });
  if (copiedSeeds.length !== POSTGRES_SEED_FILES.length) {
    throw new Error(
      `Expected ${POSTGRES_SEED_FILES.length} canonical PostgreSQL seeds, `
      + `but refreshed ${copiedSeeds.length}; refusing to remove database volumes.`,
    );
  }
  await copyAdventureWorksSeed({ targetDir });
  console.log(
    `[seeds] Refreshed ${copiedSeeds.length + generatedSeeds.length + 2} installer-owned `
    + "database seed files from the current installer.",
  );
}

function runDockerCompose(targetDir, args, failureMessage) {
  const result = spawnSync("docker", ["compose", ...args], {
    cwd: targetDir,
    stdio: "inherit",
  });
  if (result.status !== 0) {
    throw new Error(`${failureMessage} (exit code ${result.status ?? "unknown"}).`);
  }
}

async function refreshReleaseArtifacts(targetDir) {
  const manifestPath = path.join(targetDir, "docker", "artifact-manifest.json");
  const manifest = JSON.parse(await fs.readFile(manifestPath, "utf8"));
  const artifacts = Array.isArray(manifest.artifacts) ? manifest.artifacts : [];
  const releaseChannel = normalizeChoice(manifest.releaseChannel ?? "dev", ["dev", "prod"]);
  const sharedToken = process.env.EVERYARROW_GITHUB_TOKEN ?? process.env.GH_TOKEN ?? "";
  const tokens = {
    console: process.env.EVERYARROW_UI_GITHUB_TOKEN ?? sharedToken,
    internals: process.env.EVERYARROW_INTERNALS_GITHUB_TOKEN ?? sharedToken,
  };
  const integrityPath = path.join(targetDir, "docker", "plugin-jars", "plugin-integrity.json");
  const integrity = existsSync(integrityPath)
    ? JSON.parse(await fs.readFile(integrityPath, "utf8"))
    : null;
  let refreshed = 0;
  let checked = 0;

  for (const artifact of artifacts.filter((entry) => entry.repository)) {
    checked += 1;
    const definition = releaseArtifactDefinition(artifact.component, releaseChannel);
    const token = definition.tokenKind === "console" ? tokens.console : tokens.internals;
    requireToken(
      token,
      definition.tokenKind === "console"
        ? "EVERYARROW_UI_GITHUB_TOKEN"
        : "EVERYARROW_INTERNALS_GITHUB_TOKEN",
    );
    const release = await resolveGithubRelease({
      repository: artifact.repository,
      token,
      tagPrefix: definition.tagPrefix,
    });
    const destination = safeArtifactDestination(targetDir, artifact.destination);
    const localSha = existsSync(destination)
      ? sha256(await fs.readFile(destination))
      : "";
    if (release.tag_name === artifact.releaseTag && localSha === artifact.sha256) {
      console.log(`[artifacts] ${artifact.component} is current at ${release.tag_name}; skipping download.`);
      continue;
    }

    const downloaded = await downloadVerifiedReleaseAsset({
      repository: artifact.repository,
      release,
      token,
      assetPattern: definition.assetPattern,
    });
    await fs.mkdir(path.dirname(destination), { recursive: true });
    const temporary = `${destination}.refresh-${process.pid}`;
    await fs.writeFile(temporary, downloaded.bytes);
    await fs.rename(temporary, destination);
    artifact.releaseTag = release.tag_name;
    artifact.asset = downloaded.name;
    artifact.sha256 = downloaded.sha256;
    if (integrity && artifact.component.startsWith("plugin:")) {
      const integrityKey = path.relative(
        path.join(targetDir, "docker", "plugin-jars"),
        destination,
      ).replaceAll("\\", "/");
      integrity.jars[integrityKey] = downloaded.sha256;
    }
    refreshed += 1;
  }

  manifest.refreshedAt = new Date().toISOString();
  await fs.writeFile(manifestPath, `${JSON.stringify(manifest, null, 2)}\n`);
  if (integrity) {
    await fs.writeFile(integrityPath, `${JSON.stringify(integrity, null, 2)}\n`);
  }
  console.log(`[artifacts] Refresh complete: ${refreshed} updated, ${checked - refreshed} unchanged.`);
}

function releaseArtifactDefinition(component, releaseChannel) {
  if (component === "console") {
    return {
      tokenKind: "console",
      tagPrefix: releaseChannel === "dev" ? "console-dev-v" : "console-prod-v",
      assetPattern: /^everyarrow-console-(dev|prod)-[^/]+\.tar\.gz$/,
    };
  }
  if (component === "dittoe-runner") {
    return {
      tokenKind: "internals",
      tagPrefix: releaseChannel === "dev" ? "dittoe-runner-dev-v" : "dittoe-runner-v",
      assetPattern: /^dittoe-runner\.jar$/,
    };
  }
  if (component.startsWith("plugin:")) {
    const pluginId = component.slice("plugin:".length);
    const plugin = PLUGIN_RELEASES[pluginId];
    if (plugin) {
      return {
        tokenKind: "internals",
        tagPrefix: releaseChannel === "dev" ? plugin.devTagPrefix : plugin.tagPrefix,
        assetPattern: plugin.assetPattern,
      };
    }
  }
  throw new Error(`Artifact '${component}' does not have a release refresh mapping.`);
}

function safeArtifactDestination(targetDir, destination) {
  const resolvedTarget = path.resolve(targetDir);
  const resolvedDestination = path.resolve(targetDir, String(destination ?? ""));
  if (!resolvedDestination.startsWith(`${resolvedTarget}${path.sep}`)) {
    throw new Error(`Artifact destination escapes the generated project: ${destination}`);
  }
  return resolvedDestination;
}

function checkSync(name, fn) {
  try {
    const ok = fn();
    return { name, ok, detail: ok ? "" : "not available" };
  } catch (error) {
    return { name, ok: false, detail: error.message };
  }
}

function commandOk(command, args) {
  const result = spawnSync(command, args, { stdio: "ignore" });
  return result.status === 0;
}

async function checkPort(name, port) {
  if (!port) {
    return { name, ok: false, detail: "missing from .env" };
  }
  return new Promise((resolve) => {
    const socket = net.connect(Number(port), "127.0.0.1");
    socket.on("connect", () => {
      socket.destroy();
      resolve({ name, ok: true, detail: `localhost:${port}` });
    });
    socket.on("error", () => resolve({ name, ok: false, detail: `localhost:${port} is not accepting connections` }));
    socket.setTimeout(1500, () => {
      socket.destroy();
      resolve({ name, ok: false, detail: `localhost:${port} timed out` });
    });
  });
}

async function checkHttp(name, url) {
  return new Promise((resolve) => {
    const request = httpClient(url).get(url, { timeout: 3000 }, (response) => {
      response.resume();
      resolve({ name, ok: response.statusCode >= 200 && response.statusCode < 300, detail: `${response.statusCode} ${url}` });
    });
    request.on("timeout", () => {
      request.destroy();
      resolve({ name, ok: false, detail: `${url} timed out` });
    });
    request.on("error", (error) => resolve({ name, ok: false, detail: error.message }));
  });
}

async function checkHttpReachable(name, url) {
  return new Promise((resolve) => {
    const request = httpClient(url).get(url, { timeout: 3000 }, (response) => {
      response.resume();
      resolve({ name, ok: response.statusCode < 500, detail: `${response.statusCode} ${url}` });
    });
    request.on("timeout", () => {
      request.destroy();
      resolve({ name, ok: false, detail: `${url} timed out` });
    });
    request.on("error", (error) => resolve({ name, ok: false, detail: error.message }));
  });
}

function httpClient(url) {
  return String(url || "").startsWith("https:") ? https : http;
}

async function checkServiceCall(name, url, apiKey, payload) {
  if (!apiKey) {
    return { name, ok: false, detail: "EVERYARROW_OWNER_API_KEY missing from .env" };
  }

  return new Promise((resolve) => {
    const body = JSON.stringify(payload);
    const request = http.request(url, {
      method: "POST",
      timeout: 5000,
      headers: {
        "content-type": "application/json",
        "content-length": Buffer.byteLength(body),
        "x-api-key": apiKey,
      },
    }, (response) => {
      let responseBody = "";
      response.setEncoding("utf8");
      response.on("data", (chunk) => {
        responseBody += chunk;
      });
      response.on("end", () => {
        const ok = response.statusCode >= 200 && response.statusCode < 300 && !/"error"\s*:/.test(responseBody);
        resolve({
          name,
          ok,
          detail: `${response.statusCode} ${url}`,
        });
      });
    });
    request.on("timeout", () => {
      request.destroy();
      resolve({ name, ok: false, detail: `${url} timed out` });
    });
    request.on("error", (error) => resolve({ name, ok: false, detail: error.message }));
    request.write(body);
    request.end();
  });
}

async function checkApiKeyResolve(name, url, apiKey) {
  if (!apiKey) {
    return { name, ok: false, detail: "EVERYARROW_OWNER_API_KEY missing from .env" };
  }

  return new Promise((resolve) => {
    const request = http.get(url, {
      timeout: 5000,
      headers: {
        "x-api-key": apiKey,
      },
    }, (response) => {
      let responseBody = "";
      response.setEncoding("utf8");
      response.on("data", (chunk) => {
        responseBody += chunk;
      });
      response.on("end", () => {
        const ok = response.statusCode >= 200
          && response.statusCode < 300
          && /"status"\s*:\s*"success"/.test(responseBody);
        resolve({
          name,
          ok,
          detail: `${response.statusCode} ${url}`,
        });
      });
    });
    request.on("timeout", () => {
      request.destroy();
      resolve({ name, ok: false, detail: `${url} timed out` });
    });
    request.on("error", (error) => resolve({ name, ok: false, detail: error.message }));
  });
}

async function checkWorkspace(targetDir, workspaceDir) {
  const workspacePath = path.join(targetDir, workspaceDir || DEFAULTS.workspaceDir);
  try {
    await fs.mkdir(workspacePath, { recursive: true });
    const probe = path.join(workspacePath, ".doctor-write-test");
    await fs.writeFile(probe, new Date().toISOString());
    await fs.unlink(probe);
    return { name: "workspace mount folder", ok: true, detail: workspacePath };
  } catch (error) {
    return { name: "workspace mount folder", ok: false, detail: error.message };
  }
}

async function readEnv(envPath) {
  const content = await fs.readFile(envPath, "utf8");
  const env = {};
  for (const line of content.split(/\r?\n/)) {
    if (!line || line.trim().startsWith("#") || !line.includes("=")) {
      continue;
    }
    const index = line.indexOf("=");
    env[line.slice(0, index)] = line.slice(index + 1);
  }
  return env;
}

function printSuccess(targetDir, a) {
  const authLine = a.mode === "cloud"
    ? "Auth: registration, activation, then hosted Keycloak"
    : `Keycloak: http://localhost:${a.keycloakPort}`;
  const backendLine = a.mode === "cloud"
    ? `Cloud backend: ${a.cloudBackendUri}`
    : `Event Manager: http://localhost:${a.eventManagerPort}/health`;

  console.log(`
EveryArrow Docker stack is ready.

Folder: ${targetDir}
Infrastructure mode: ${a.mode}
Console: http://localhost:${a.consolePort}
${authLine}
${backendLine}
Workspace: ${path.join(targetDir, a.workspaceDir)} -> /workspace

Next:
  cd ${shellQuote(targetDir)}
  docker compose up --build
  npx create-everyarrow doctor .
`);
}

function printHelp() {
  console.log(`Usage:
  create-everyarrow init [folder] [--yes] [--force]
  create-everyarrow doctor [folder]
  create-everyarrow up [folder]
  create-everyarrow down [folder]
  create-everyarrow logs [folder]

Common init flags:
  --product platform|dittoe|perch|all
  --mode cloud|local|aws
  --swarm-runner-provider DOCKER|EC2
  --enable-mfa
  --disable-mfa
  --fresh
  --refresh-artifacts
  --registration-claim-secret SECRET
  --docker-runner-id ID
  --docker-runner-pool-size COUNT
  --docker-runner-memory-mb MB
  --docker-runner-reserved-memory-mb MB
  --docker-runner-pool-max COUNT
  --swarm-max-concurrent-runners COUNT
  --platform-api-key KEY
  --cloud-keycloak-url URL
  --keycloak-realm REALM
  --keycloak-client-id CLIENT
  --admin-email EMAIL
  --workspace-dir DIR
  --aws-profile PROFILE
  --aws-region REGION
  --aws-s3-bucket BUCKET
  --demo-s3-bucket BUCKET
  --demo-s3-prefix PREFIX
  --demo-bigquery-project PROJECT
  --demo-bigquery-dataset DATASET
  --demo-bigquery-service-account-key BASE64_JSON
  --demo-bigquery-service-account-key-file PATH
  --swarm-amq-host HOST
  --swarm-amq-bind-address PRIVATE_IPV4
  --swarm-ec2-ami-id AMI
  --swarm-ec2-security-group SG
  --swarm-ec2-iam-role ROLE
  --efs-file-system-id FS
  --efs-access-point-id AP
  --skip-aws-validate
  --release-channel dev|prod
  --console-release-tag TAG
  --dittoe-runner-release-tag TAG
  --product-release-repository OWNER/REPO
  --detach
  --seed-sql-dir DIR
  --everyarrow-context DIR
  --event-manager-context DIR
  --dittoe-engine-context DIR
  --allow-unsupported-cloud-redirect

Docker output:
  create-everyarrow up streams build and service logs by default.
  Pass --fresh to refresh changed release artifacts, remove this project's containers and
  volumes, recreate the databases from seed SQL, and force-recreate the complete stack.
  Pass --refresh-artifacts to update only changed release artifacts before recreating services.
  Pass --detach to run in the background.
  create-everyarrow logs streams the latest 200 lines and follows new output.
  Pass --tail COUNT or --no-follow to change log behavior.

Optional release authentication:
  EVERYARROW_GITHUB_TOKEN                 Token for authenticated GitHub downloads
  EVERYARROW_RELEASE_REPOSITORY           Defaults to EveryArrow/everyarrow

Public product releases can be downloaded without a token.

Tokens need repository Contents: read access (plus the included metadata read). They are used only during
generation and are never written to the generated project. Environment variables are
recommended instead of command-line token flags so credentials do not appear in shell history.

Note:
  Hosted cloud Keycloak must accept local login callbacks on the selected Console origin.
  The current hosted client accepts http://localhost:3000/.
`);
}

function sha256(value) {
  return createHash("sha256").update(value).digest("hex");
}

function formatBytes(bytes) {
  if (bytes < 1024) {
    return `${bytes} B`;
  }
  if (bytes < 1024 * 1024) {
    return `${(bytes / 1024).toFixed(1)} KiB`;
  }
  return `${(bytes / 1024 / 1024).toFixed(1)} MiB`;
}

function sqlString(value) {
  return String(value).replace(/'/g, "''");
}

function yamlQuote(value) {
  return JSON.stringify(String(value));
}

function shellQuote(value) {
  if (/^[A-Za-z0-9_./-]+$/.test(value)) {
    return value;
  }
  return `'${value.replace(/'/g, "'\\''")}'`;
}

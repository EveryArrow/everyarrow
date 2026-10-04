# Build subsystem module; canonical location is scripts/build/lib.
Set-StrictMode -Version Latest

$script:JavaBuilderImage = "maven:3.9.11-eclipse-temurin-21@sha256:6fdc855a6ed81d288ca7ca37ac6ff5e9308b612485c0801d70b25a858c83d237"
$script:JavaRuntimeImage = "eclipse-temurin:21.0.11_10-jre-ubi10-minimal@sha256:4863eff777ff4da1b3bf4261e571c20ef5ee4be37aa8c8dfba88bc01269e5eca"
$script:NodeBuilderImage = "node:22.17.0-alpine3.22@sha256:fc3e945f920b7e3000cd1af86c4ae406ec70c72f328b667baf0f3a8910d69eed"
$script:NginxRuntimeImage = "nginx:1.30.4-alpine@sha256:97d490c12ba55b4946b01546d1c3ed324e8d41ab1c9fcb2a616aa470620e5b46"

function Assert-EveryArrowInstallationAuthority {
    param(
        [Parameter(Mandatory)][string]$ModuleRoot,
        [ValidateSet('Production', 'Development')][string]$Profile = 'Production',
        [string]$BundlePath = ''
    )

    if ([string]::IsNullOrWhiteSpace($BundlePath)) { $BundlePath = Join-Path $ModuleRoot 'src/main/resources/META-INF/everyarrow/installation-authority.json' }
    if (!(Test-Path -LiteralPath $bundlePath -PathType Leaf)) { throw 'Installation authority bundle is missing from the canonical source snapshot.' }
    if ((Get-Item -LiteralPath $bundlePath).Length -gt 65536) { throw 'Installation authority bundle exceeds the runtime size limit.' }
    $bundle = Get-Content -LiteralPath $bundlePath -Raw | ConvertFrom-Json
    foreach ($property in $bundle.PSObject.Properties.Name) {
        if ($property -notin @('version', 'issuer', 'endpoint', 'keys', 'environment', 'compilationOnly')) { throw 'Unexpected field in public installation authority bundle.' }
    }
    $environment = $bundle.PSObject.Properties['environment']
    if ($Profile -eq 'Development') {
        if ($null -eq $environment -or [string]$environment.Value -ne 'development') { throw 'Development builds require an explicitly marked development trust bundle.' }
    } elseif ($null -ne $environment) {
        throw 'Environment-specific trust cannot be used for a production release.'
    }
    if ([int]$bundle.version -ne 1 -or [string]$bundle.issuer -ne 'EveryArrow') { throw 'Unsupported installation authority bundle.' }
    $compileProperty = $bundle.PSObject.Properties['compilationOnly']
    if ($null -ne $compileProperty) {
        if ($Profile -ne 'Development' -or $compileProperty.Value -isnot [bool] -or !$compileProperty.Value -or
            $null -ne $bundle.endpoint -or @($bundle.keys).Count -ne 0) { throw 'Compile-only trust must be explicitly development, with no endpoint or verification keys.' }
        $privateFiles = @(Get-ChildItem -LiteralPath $ModuleRoot -Recurse -File | Where-Object { $_.Name -in @('installation-state.json','installation.lock') -or $_.Extension -in @('.pk8','.p8') })
        if ($privateFiles.Count) { throw 'Private installation state is present in the product authorization source context.' }
        return
    }
    $endpoint = $null
    if (![Uri]::TryCreate([string]$bundle.endpoint, [UriKind]::Absolute, [ref]$endpoint) -or
        $endpoint.Scheme -ne 'https' -or ![string]::IsNullOrEmpty($endpoint.UserInfo) -or
        $endpoint.AbsolutePath -ne '/' -or
        ![string]::IsNullOrEmpty($endpoint.Query) -or ![string]::IsNullOrEmpty($endpoint.Fragment) -or @($bundle.keys).Count -eq 0) {
        throw 'Production activation assets are not provisioned: an approved EA HTTPS endpoint and verification keys are required before customer distribution.'
    }
    $hasCurrentKey = $false
    if ($Profile -eq 'Development' -and $endpoint.Host -notin @('localhost', '127.0.0.1', '[::1]', 'host.docker.internal')) {
        throw 'Development authority must use a local HTTPS host.'
    }
    if ($Profile -eq 'Production' -and ($endpoint.IsLoopback -or $endpoint.Host -eq 'host.docker.internal')) {
        throw 'A local authority cannot be used for a production release.'
    }
    $now = [DateTimeOffset]::UtcNow
    $keyIds = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($key in @($bundle.keys)) {
        foreach ($property in $key.PSObject.Properties.Name) {
            if ($property -notin @('kid', 'publicKey', 'validFrom', 'validUntil')) { throw 'Unexpected field in public verification key.' }
        }
        if ($Profile -eq 'Development' -and [string]$key.kid -notmatch '^dev-') { throw 'Development verification key ids must start with dev-.' }
        if ($Profile -eq 'Production' -and [string]$key.kid -match '^dev-') { throw 'Development verification keys cannot be used for a production release.' }
        if ([string]::IsNullOrWhiteSpace([string]$key.kid) -or !$keyIds.Add([string]$key.kid)) { throw 'Invalid or duplicate installation authority key id.' }
        $bytes = [Convert]::FromBase64String([string]$key.publicKey)
        if ($bytes.Length -ne 44 -or [BitConverter]::ToString($bytes, 0, 12) -ne '30-2A-30-05-06-03-2B-65-70-03-21-00') { throw 'Installation authority requires X.509 Ed25519 public keys.' }
        $from = [DateTimeOffset]::Parse([string]$key.validFrom)
        $until = [DateTimeOffset]::Parse([string]$key.validUntil)
        if ($from -le $now -and $now -lt $until) { $hasCurrentKey = $true }
        if ($until -le $from -or $until -le $now) { throw 'Invalid or retired installation authority key window.' }
    }
    if (!$hasCurrentKey) { throw 'Installation authority bundle has no currently valid verification key.' }
    # This module contains client source and public trust only. Runtime keys/state never enter a build context.
    $stateFiles = @(Get-ChildItem -LiteralPath $ModuleRoot -Recurse -File | Where-Object {
        $_.Name -in @('installation-state.json', 'installation.lock') -or $_.Extension -in @('.pk8', '.p8')
    })
    if ($stateFiles.Count -gt 0) { throw 'Private installation state is present in the product authorization source context.' }
}

function Get-EveryArrowBuildTrustProfile {
    param([Parameter(Mandatory)]$SourceBuild)
    $property = $SourceBuild.PSObject.Properties['trustProfile']
    $profile = if ($null -eq $property) { 'Production' } else { [string]$property.Value }
    if ($profile -notin @('Production', 'Development')) { throw 'Unsupported source trust profile.' }
    Assert-EveryArrowInstallationAuthority -ModuleRoot ([string]$SourceBuild.snapshots.installationAuthorization) -Profile $profile
    if ($profile -eq 'Development') {
        $path = Join-Path ([string]$SourceBuild.snapshots.installationAuthorization) 'src/main/resources/META-INF/everyarrow/installation-authority.json'
        if ([string]$SourceBuild.developmentTrustSha256 -ne (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash) {
            throw 'Development trust no longer matches the source manifest.'
        }
    }
    return $profile
}

function Get-EveryArrowBuildImageTag {
    param([Parameter(Mandatory)][string]$Tag, [ValidateSet('Production', 'Development')][string]$Profile = 'Production')
    if ($Profile -eq 'Development') { return "${Tag}-development" }
    return $Tag
}

function ConvertTo-DockerContextName {
    param([Parameter(Mandatory)][string]$Value)

    $name = $Value.ToLowerInvariant() -replace '[^a-z0-9_.-]', '-'
    $name = $name.Trim('-', '.', '_')
    if ([string]::IsNullOrWhiteSpace($name)) {
        throw "Cannot create a Docker build-context name from '$Value'."
    }
    return $name
}

function ConvertTo-DockerLabelValue {
    param([Parameter(Mandatory)][AllowEmptyString()][string]$Value)

    return $Value.Replace('\', '\\').Replace('"', '\"')
}

function Get-EveryArrowRelativeChildPath {
    param(
        [Parameter(Mandatory)][string]$ParentPath,
        [Parameter(Mandatory)][string]$ChildPath
    )

    $parent = [IO.Path]::GetFullPath($ParentPath).TrimEnd([IO.Path]::DirectorySeparatorChar, [IO.Path]::AltDirectorySeparatorChar)
    $child = [IO.Path]::GetFullPath($ChildPath)
    $prefix = $parent + [IO.Path]::DirectorySeparatorChar
    if (!$child.StartsWith($prefix, [StringComparison]::OrdinalIgnoreCase)) {
        throw "Path '$child' is not contained by parent '$parent'."
    }

    return $child.Substring($prefix.Length).Replace('\', '/')
}

function Get-EveryArrowPluginSourceDirectory {
    param([Parameter(Mandatory)][object]$Plugin)

    $runtimeId = [string]$Plugin.runtimeId
    if ($runtimeId -notmatch '^[A-Za-z0-9][A-Za-z0-9_.-]*$') {
        throw "Plugin has an invalid runtime id '$runtimeId'."
    }
    $sourceDirectory = $runtimeId
    foreach ($propertyName in @('sourceDirectory', 'name')) {
        $property = $Plugin.PSObject.Properties[$propertyName]
        if ($null -ne $property -and ![string]::IsNullOrWhiteSpace([string]$property.Value)) {
            $sourceDirectory = [string]$property.Value
            break
        }
    }
    if ($sourceDirectory -notmatch '^[A-Za-z0-9][A-Za-z0-9_.-]*$') {
        throw "Plugin '$runtimeId' has an invalid source directory '$sourceDirectory'."
    }
    return $sourceDirectory
}

function Get-EveryArrowEventManagerDockerfile {
    param(
        [Parameter(Mandatory)][object[]]$Plugins,
        [Parameter(Mandatory)][string]$CoreRevision,
        [Parameter(Mandatory)][string]$InternalsRevision,
        [Parameter(Mandatory)][string]$SurfaceId,
        [Parameter(Mandatory)][string]$ReleaseVersion
    )

    $lines = [Collections.Generic.List[string]]::new()
    $lines.Add('# syntax=docker/dockerfile:1.7')
    $lines.Add("ARG JAVA_BUILDER_IMAGE=$script:JavaBuilderImage")
    $lines.Add("ARG JAVA_RUNTIME_IMAGE=$script:JavaRuntimeImage")
    $lines.Add('FROM ${JAVA_BUILDER_IMAGE} AS core-builder')
    $lines.Add('ARG RUN_TESTS=true')
    $lines.Add('WORKDIR /src/everyarrow')
    $lines.Add('COPY --from=product . .')
    $lines.Add('COPY --from=product plugins/LICENSE /src/plugins/LICENSE')
    $lines.Add('RUN --mount=type=cache,id=everyarrow-maven,target=/root/.m2 mvn --batch-mode --no-transfer-progress -DskipTests clean install && mkdir -p /opt/everyarrow-maven-repository && cp -a /root/.m2/repository/. /opt/everyarrow-maven-repository/')
    $lines.Add('RUN if [ "$RUN_TESTS" = "true" ]; then mvn --batch-mode --no-transfer-progress -Dmaven.repo.local=/opt/everyarrow-maven-repository -pl event-manager -am test; fi')
    $lines.Add('')
    $pluginStages = [Collections.Generic.List[object]]::new()
    foreach ($plugin in $Plugins) {
        $runtimeId = [string]$plugin.runtimeId
        $artifactId = [string]$plugin.artifactId
        $sourceDirectory = Get-EveryArrowPluginSourceDirectory -Plugin $plugin
        $contextName = ConvertTo-DockerContextName -Value "plugin-$runtimeId"
        $stageName = ConvertTo-DockerContextName -Value "built-$runtimeId"
        $outputDirectory = "/out/plugins/$runtimeId"
        $lines.Add("FROM core-builder AS $stageName")
        $lines.Add("COPY --from=$contextName . /src/plugins/$sourceDirectory")
        $testArguments = ''
        if ($runtimeId -eq 'plugin-health-monitor') {
            $contractPaths = [Collections.Generic.List[string]]::new()
            foreach ($contractPlugin in $Plugins) {
                $contractDirectory = Get-EveryArrowPluginSourceDirectory -Plugin $contractPlugin
                $manifestRelativePath = 'src/main/resources/META-INF/everyarrow/plugin.json'
                $manifestPath = "/src/plugins/$contractDirectory/$manifestRelativePath"
                $contractPaths.Add($manifestPath)
                if ([string]$contractPlugin.runtimeId -ne $runtimeId) {
                    $contractContext = ConvertTo-DockerContextName -Value "plugin-$([string]$contractPlugin.runtimeId)"
                    $lines.Add("COPY --from=$contractContext $manifestRelativePath $manifestPath")
                }
            }
            $testArguments = ' -Deveryarrow.health.contractManifests=' + ($contractPaths -join ',')
        }
        $lines.Add("RUN mvn --batch-mode --no-transfer-progress -Dmaven.repo.local=/opt/everyarrow-maven-repository -f /src/plugins/$sourceDirectory/pom.xml -DskipTests clean package")
        $lines.Add(('RUN if [ "$RUN_TESTS" = "true" ]; then mvn --batch-mode --no-transfer-progress -Dmaven.repo.local=/opt/everyarrow-maven-repository -f /src/plugins/{0}/pom.xml{1} test; fi' -f $sourceDirectory, $testArguments))
        $lines.Add(('RUN set -eu; set -- $(find /src/plugins/{0}/target -maxdepth 1 -type f -name ''{1}*.jar'' ! -name ''original-*'' ! -name ''*-sources.jar'' ! -name ''*-javadoc.jar'' ! -name ''*-tests.jar''); test "$#" -eq 1; mkdir -p {2}; cp "$1" {2}/' -f $sourceDirectory, $artifactId, $outputDirectory))
        $lines.Add('')
        $pluginStages.Add([pscustomobject]@{
                runtimeId = $runtimeId
                stageName = $stageName
            })
    }

    $lines.Add('FROM core-builder AS plugin-assembly')
    foreach ($pluginStage in $pluginStages) {
        $lines.Add(('COPY --from={0} /out/plugins/{1}/ /out/plugins/{1}/' -f $pluginStage.stageName, $pluginStage.runtimeId))
    }
    $lines.Add('RUN set -eu; manifest=/out/plugins/plugin-integrity.json; list=/tmp/everyarrow-plugin-jars.txt; find /out/plugins -mindepth 2 -maxdepth 2 -type f -name ''*.jar'' | sort > "$list"; test -s "$list"; printf ''{"schemaVersion":1,"algorithm":"SHA-256","jars":{'' > "$manifest"; first=true; while IFS= read -r jar; do relative="${jar#/out/plugins/}"; digest="$(sha256sum "$jar" | awk ''{print $1}'')"; if [ "$first" = true ]; then first=false; else printf '','' >> "$manifest"; fi; printf ''"%s":"%s"'' "$relative" "$digest" >> "$manifest"; done < "$list"; printf ''}}\n'' >> "$manifest"')
    $lines.Add('')

    $lines.Add('FROM ${JAVA_RUNTIME_IMAGE} AS runtime')
    $lines.Add('WORKDIR /opt/everyarrow/event-manager')
    $lines.Add(('LABEL org.opencontainers.image.revision="{0}"' -f (ConvertTo-DockerLabelValue $CoreRevision)))
    $lines.Add(('LABEL com.everyarrow.product.revision="{0}"' -f (ConvertTo-DockerLabelValue $InternalsRevision)))
    $lines.Add(('LABEL com.everyarrow.surface="{0}"' -f (ConvertTo-DockerLabelValue $SurfaceId)))
    $lines.Add(('LABEL com.everyarrow.release.version="{0}"' -f (ConvertTo-DockerLabelValue $ReleaseVersion)))
    $lines.Add('COPY --from=core-builder --chown=10001:10001 /src/everyarrow/event-manager/target/event-engine-1.0.jar event-engine.jar')
    $lines.Add('COPY --from=plugin-assembly --chown=10001:10001 /out/plugins/ plugin-jars/')
    $lines.Add('COPY --from=product --chown=10001:10001 event-manager/docker/entrypoint.sh /usr/local/bin/everyarrow-event-manager')
    $lines.Add('RUN chmod +x /usr/local/bin/everyarrow-event-manager && mkdir -p config plugin-jars plugins /var/log/everyarrow/event-manager && chown -R 10001:10001 /opt/everyarrow /var/log/everyarrow')
    $lines.Add('ENV EVENT_ENGINE_HTTP_HOST=0.0.0.0 EVENT_ENGINE_HTTP_PORT=8080 EA_EVENT_MANAGER_MODE=local EA_LOG_ROOT=/var/log/everyarrow EA_PLUGIN_ROOT=/opt/everyarrow/event-manager/plugins')
    $lines.Add('EXPOSE 8080')
    $lines.Add('USER 10001:10001')
    $lines.Add('ENTRYPOINT ["everyarrow-event-manager"]')
    return ($lines -join "`n") + "`n"
}

function Get-EveryArrowConsoleNginxConfiguration {
    param(
        [Parameter(Mandatory)][string]$TemplatePath,
        [Parameter(Mandatory)][ValidateSet('event-manager', 'cloud-api-proxy')][string]$ApiService
    )
    $template = [IO.File]::ReadAllText($TemplatePath)
    if (!$template.Contains('__EVERYARROW_API_UPSTREAM__')) {
        throw 'Console nginx template is missing its upstream placeholder.'
    }
    return $template.Replace('__EVERYARROW_API_UPSTREAM__', "http://${ApiService}:8080")
}

function Get-EveryArrowConsoleDockerfile {
    param(
        [Parameter(Mandatory)][string]$UiRevision,
        [Parameter(Mandatory)][string]$ReleaseVersion
    )

    return @"
# syntax=docker/dockerfile:1.7
ARG NODE_BUILDER_IMAGE=$script:NodeBuilderImage
ARG NGINX_RUNTIME_IMAGE=$script:NginxRuntimeImage
ARG RUN_TESTS=true
FROM `${NODE_BUILDER_IMAGE} AS dependencies
WORKDIR /src/console
COPY --from=console-source package.json package-lock.json ./
RUN --mount=type=cache,id=everyarrow-npm,target=/root/.npm npm ci --no-audit --no-fund

FROM dependencies AS test
ARG RUN_TESTS
COPY --from=console-source . .
RUN if [ "`$RUN_TESTS" = "true" ]; then npm test; fi && mkdir -p /out && touch /out/tests-passed

FROM dependencies AS builder
COPY --from=console-source . .
RUN npm run build && mkdir -p /out && tar -czf /out/console.tar.gz -C dist .

FROM builder AS verified-builder
COPY --from=test /out/tests-passed /out/tests-passed

FROM `${NGINX_RUNTIME_IMAGE} AS runtime
LABEL org.opencontainers.image.revision="$(ConvertTo-DockerLabelValue $UiRevision)"
LABEL com.everyarrow.release.version="$(ConvertTo-DockerLabelValue $ReleaseVersion)"
COPY --from=verified-builder /out/console.tar.gz /release/console.tar.gz
COPY config.js /runtime/config.js
COPY default.conf /etc/nginx/conf.d/default.conf
"@
}

function Get-EveryArrowDittoeRunnerArtifactDockerfile {
    return @"
# syntax=docker/dockerfile:1.7
ARG JAVA_BUILDER_IMAGE=$script:JavaBuilderImage
FROM `${JAVA_BUILDER_IMAGE} AS builder
ARG RUN_TESTS=true
WORKDIR /src/everyarrow
COPY --from=product installation-authorization/ ./installation-authorization/
COPY --from=product utilities/ ./utilities/
COPY --from=product dittoe-schema/ ./dittoe-schema/
COPY --from=product dittoe-engine/ ./dittoe-engine/
COPY --from=product LICENSE NOTICE LICENSES.md /src/everyarrow/
RUN --mount=type=cache,id=everyarrow-maven,target=/root/.m2 set -eu; for module in installation-authorization utilities dittoe-schema dittoe-engine; do mvn --batch-mode --no-transfer-progress -f "/src/everyarrow/`$module/pom.xml" -DskipTests clean install; done; mkdir -p /opt/everyarrow-maven-repository; cp -a /root/.m2/repository/. /opt/everyarrow-maven-repository/
COPY --from=dittoe-runner-source . /src/dittoe-runner
RUN mvn --batch-mode --no-transfer-progress -Dmaven.repo.local=/opt/everyarrow-maven-repository -f /src/dittoe-runner/pom.xml -DskipTests clean package
RUN if [ "`$RUN_TESTS" = "true" ]; then set -eu; for module in installation-authorization utilities dittoe-schema dittoe-engine; do mvn --batch-mode --no-transfer-progress -Dmaven.repo.local=/opt/everyarrow-maven-repository -f "/src/everyarrow/`$module/pom.xml" test; done; mvn --batch-mode --no-transfer-progress -Dmaven.repo.local=/opt/everyarrow-maven-repository -f /src/dittoe-runner/pom.xml test; fi
RUN set -eu; test -f /src/dittoe-runner/target/dittoe-runner.jar; mkdir -p /out; cp /src/dittoe-runner/target/dittoe-runner.jar /out/dittoe-runner.jar
RUN set -eu; mkdir -p /out/drivers /out/licenses/everyarrow; cp -a /src/everyarrow/dittoe-engine/target/drivers/. /out/drivers/; cp /src/everyarrow/LICENSE /src/everyarrow/NOTICE /src/everyarrow/LICENSES.md /out/licenses/; for module in installation-authorization utilities dittoe-schema dittoe-engine; do cp -a "/src/everyarrow/`$module/target/classes/META-INF/everyarrow/." /out/licenses/everyarrow/; done; cp -a /src/dittoe-runner/target/classes/META-INF/everyarrow/. /out/licenses/everyarrow/

FROM scratch AS artifact
COPY --from=builder /out/ /
"@
}

function Get-EveryArrowDittoeRunnerDockerfile {
    param(
        [Parameter(Mandatory)][string]$CoreRevision,
        [Parameter(Mandatory)][string]$InternalsRevision,
        [Parameter(Mandatory)][string]$ReleaseVersion
    )

    return @"
# syntax=docker/dockerfile:1.7
ARG JAVA_RUNTIME_IMAGE=$script:JavaRuntimeImage
FROM `${JAVA_RUNTIME_IMAGE} AS runtime
WORKDIR /opt/everyarrow/runner
LABEL org.opencontainers.image.revision="$(ConvertTo-DockerLabelValue $CoreRevision)"
LABEL com.everyarrow.product.revision="$(ConvertTo-DockerLabelValue $InternalsRevision)"
LABEL com.everyarrow.release.version="$(ConvertTo-DockerLabelValue $ReleaseVersion)"
COPY --chown=1000:1000 dittoe-runner.jar ./dittoe-runner.jar
COPY --chown=1000:1000 drivers/ ./drivers/
COPY --chown=1000:1000 licenses/ ./licenses/
COPY --chown=1000:1000 dittoe-runner.manifest.json dittoe-runner.jar.sha256 dittoe-runner.package.sha256 ./
RUN sha256sum --check dittoe-runner.package.sha256
COPY --chown=1000:1000 dittoe-runner.json ./dittoe-runner.json
CMD ["java", "-jar", "dittoe-runner.jar"]
"@
}

function Get-EveryArrowDockerSourceBuildImages {
    return [ordered]@{
        mavenBuilder = $script:JavaBuilderImage
        javaRuntime = $script:JavaRuntimeImage
        nodeBuilder = $script:NodeBuilderImage
        nginxRuntime = $script:NginxRuntimeImage
    }
}

Export-ModuleMember -Function @(
    'Get-EveryArrowBuildTrustProfile',
    'Get-EveryArrowBuildImageTag',
    'Assert-EveryArrowInstallationAuthority',
    'ConvertTo-DockerContextName',
    'Get-EveryArrowConsoleDockerfile',
    'Get-EveryArrowConsoleNginxConfiguration',
    'Get-EveryArrowDittoeRunnerArtifactDockerfile',
    'Get-EveryArrowDittoeRunnerDockerfile',
    'Get-EveryArrowDockerSourceBuildImages',
    'Get-EveryArrowEventManagerDockerfile',
    'Get-EveryArrowRelativeChildPath'
)

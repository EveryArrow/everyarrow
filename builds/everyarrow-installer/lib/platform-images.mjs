export const PLATFORM_IMAGE_VERSIONS = Object.freeze({
  artemis: "2.55.0",
  java: "21.0.11_10",
  keycloak: "26.7.0",
  nginx: "1.30.4",
  node: "24.18.0",
  postgres: "16.14",
});

// Image changes are reviewed upgrades. Keep the readable release tag and pin
// the multi-platform manifest so a rebuild cannot silently change its inputs.
export const PLATFORM_IMAGES = Object.freeze({
  artemis: `apache/artemis:${PLATFORM_IMAGE_VERSIONS.artemis}-alpine@sha256:9307bd393aed8757f8a9f117f2e1393acd778ec3fa480b83cef7cd04f4fa468a`,
  java: `eclipse-temurin:${PLATFORM_IMAGE_VERSIONS.java}-jre-ubi10-minimal@sha256:4863eff777ff4da1b3bf4261e571c20ef5ee4be37aa8c8dfba88bc01269e5eca`,
  keycloak: `quay.io/keycloak/keycloak:${PLATFORM_IMAGE_VERSIONS.keycloak}@sha256:0f198be292568439d700cdbfb893e69a6009bb43a94a06a945b1d3d506c76b13`,
  nginx: `nginx:${PLATFORM_IMAGE_VERSIONS.nginx}-alpine@sha256:97d490c12ba55b4946b01546d1c3ed324e8d41ab1c9fcb2a616aa470620e5b46`,
  node: `node:${PLATFORM_IMAGE_VERSIONS.node}-alpine@sha256:a0b9bf06e4e6193cf7a0f58816cc935ff8c2a908f81e6f1a95432d679c54fbfd`,
  postgres: `postgres:${PLATFORM_IMAGE_VERSIONS.postgres}-alpine3.24@sha256:57c72fd2a128e416c7fcc499958864df5301e940bca0a56f58fddf30ffc07777`,
});

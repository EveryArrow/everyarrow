import { themes as prismThemes } from "prism-react-renderer";
import type { Config } from "@docusaurus/types";
import type * as Preset from "@docusaurus/preset-classic";
import type * as OpenApiPlugin from "docusaurus-plugin-openapi-docs";

// This runs in Node.js - Don't use client-side code here (browser APIs, JSX...)

const config: Config = {
  title: "EveryArrow",
  tagline: "Data Integration Theory of Everything",
  favicon: "img/favicon.ico",
  trailingSlash: false,

  // Future flags, see https://docusaurus.io/docs/api/docusaurus-config#future
  future: {
    v4: true, // Improve compatibility with the upcoming Docusaurus v4
  },

  deploymentBranch: "gh-pages",
  // Set the production url of your site here
  url: "https://docs.everyarrow.io/",
  // Set the /<baseUrl>/ pathname under which your site is served
  // For GitHub pages deployment, it is often '/<projectName>/'
  baseUrl: "/",

  // GitHub pages deployment config.
  // If you aren't using GitHub pages, you don't need these.
  organizationName: "EveryArrow", // Usually your GitHub org/user name.
  projectName: "everyarrow", // Usually your repo name.

  onBrokenLinks: "throw",
  onBrokenMarkdownLinks: "warn",

  // Even if you don't use internationalization, you can use this field to set
  // useful metadata like html lang. For example, if your site is Chinese, you
  // may want to replace "en" with "zh-Hans".
  i18n: {
    defaultLocale: "en",
    locales: ["en"],
  },

  presets: [
    [
      "classic",
      {
        docs: {
          sidebarPath: "./sidebars.ts",
          docItemComponent: "@theme/ApiItem", // Derived from docusaurus-theme-openapi
          // Please change this to your repo.
          // Remove this to remove the "edit this page" links.
          editUrl: "https://github.com/EveryArrow/everyarrow/edit/main/docs/reference/",
        },
        // Blog temporarily disabled
        blog: false,
        theme: {
          customCss: "./src/css/custom.css",
        },
      } satisfies Preset.Options,
    ],
  ],

  themeConfig: {
    // Social card for better SEO and social media sharing
    image: "img/everyarrow-social-card.png",
    metadata: [
      {
        name: "keywords",
        content:
          "everyarrow, data integration, dittoe, data pipeline, documentation",
      },
      { name: "twitter:card", content: "summary_large_image" },
      { name: "og:type", content: "website" },
      {
        name: "og:title",
        content: "EveryArrow - Data Integration Theory of Everything",
      },
      {
        name: "og:description",
        content:
          "EveryArrow provides a clear and consistent framework for describing how any type of data is moved and transformed.",
      },
    ],
    navbar: {
      title: "EveryArrow",
      logo: {
        alt: "EveryArrow Logo",
        src: "img/logo.svg",
      },
      hideOnScroll: true,
      items: [
        {
          type: "docSidebar",
          sidebarId: "everyarrowSidebar",
          position: "left",
          label: "Documentation",
        },
        {
          href: "https://github.com/EveryArrow/everyarrow",
          label: "GitHub",
          position: "right",
        },
      ],
    },
    footer: {
      style: "dark",
      links: [
        {
          title: "Documentation",
          items: [
            {
              label: "Introduction",
              to: "/docs/intro",
            },
          ],
        },
        {
          title: "More",
          items: [
            {
              label: "GitHub",
              href: "https://github.com/EveryArrow/everyarrow",
            },
          ],
        },
      ],
      copyright: `Copyright © ${new Date().getFullYear()} EveryArrow, Inc. All rights reserved.`,
    },
    prism: {
      theme: prismThemes.github,
      darkTheme: prismThemes.dracula,
    },
  } satisfies Preset.ThemeConfig,

  plugins: [
    [
      "docusaurus-plugin-openapi-docs",
      {
        id: "api", // plugin id
        docsPluginId: "classic", // configured for preset-classic
        config: {
          everyarrow_perch: {
            specPath: "openapi/everyarrow-perch.yaml",
            outputDir: "docs/Developer Guide/API Reference/Perch",
            sidebarOptions: {
              groupPathsBy: "tag",
            },
          } satisfies OpenApiPlugin.Options,
          everyarrow_console: {
            specPath: "openapi/everyarrow-console.yaml",
            outputDir: "docs/Developer Guide/API Reference/Console",
            sidebarOptions: {
              groupPathsBy: "tag",
            },
          } satisfies OpenApiPlugin.Options,
          everyarrow_security: {
            specPath: "openapi/everyarrow-security.yaml",
            outputDir: "docs/Developer Guide/API Reference/Security",
            sidebarOptions: {
              groupPathsBy: "tag",
            },
          } satisfies OpenApiPlugin.Options,
          everyarrow: {
            specPath: "openapi/everyarrow.yaml",
            outputDir: "docs/Developer Guide/API Reference/EveryArrow",
            sidebarOptions: {
              groupPathsBy: "tag",
            },
          } satisfies OpenApiPlugin.Options,
        },
      },
    ],
  ],
  themes: ["docusaurus-theme-openapi-docs"], // export theme components
};

export default config;

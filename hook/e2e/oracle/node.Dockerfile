FROM node:22.21.1-alpine3.22
ENV ORACLE_PACKAGES="@yarnpkg/lockfile@1.1.0 @yarnpkg/parsers@3.1.0 js-yaml@4.3.2 argparse@2.0.1 tslib@2.9.1 jsonc-parser@3.3.1 minimatch@3.1.2 brace-expansion@1.1.12 balanced-match@1.0.2 concat-map@0.0.1"
WORKDIR /opt/oracle
RUN npm install --no-save --no-package-lock --ignore-scripts --no-audit --no-fund $ORACLE_PACKAGES \
    && node -e ' \
        const fs = require("fs"); \
        const pinned = process.env.ORACLE_PACKAGES.split(" ").sort(); \
        const installed = []; \
        for (const entry of fs.readdirSync("node_modules")) { \
            const names = entry.startsWith("@") ? fs.readdirSync("node_modules/" + entry).map((name) => entry + "/" + name) : [entry]; \
            for (const name of names) { \
                if (name.startsWith(".")) continue; \
                installed.push(name + "@" + require("/opt/oracle/node_modules/" + name + "/package.json").version); \
            } \
        } \
        installed.sort(); \
        if (JSON.stringify(installed) !== JSON.stringify(pinned)) { console.error("installed", installed, "pinned", pinned); process.exit(1); } \
        if (fs.readdirSync("node_modules", { recursive: true }).some((path) => path.split("/").filter((part) => part === "node_modules").length > 0)) { console.error("nested node_modules"); process.exit(1); }'
ENV NODE_PATH=/opt/oracle/node_modules

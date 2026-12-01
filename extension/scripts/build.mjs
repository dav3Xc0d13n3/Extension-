import { build } from "vite";
import { readFile, writeFile } from "node:fs/promises";
import { resolve, dirname } from "node:path";
import { fileURLToPath } from "node:url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const root = resolve(__dirname, "..");
const includeSidePanel = process.argv.includes("--sidepanel");

async function run() {
  await build({
    root,
    configFile: resolve(root, "vite.config.ts")
  });

  await build({
    configFile: false,
    root,
    publicDir: false,
    build: {
      outDir: "dist",
      emptyOutDir: false,
      minify: true,
      lib: {
        entry: resolve(root, "src/background/service-worker.ts"),
        formats: ["es"],
        fileName: () => "background.js"
      }
    }
  });

  await build({
    configFile: false,
    root,
    publicDir: false,
    build: {
      outDir: "dist",
      emptyOutDir: false,
      minify: true,
      lib: {
        entry: resolve(root, "src/content/content-script.ts"),
        name: "NemoContentScript",
        formats: ["iife"],
        fileName: () => "content-script.js"
      }
    }
  });

  const manifestPath = resolve(root, "dist/manifest.json");
  const raw = await readFile(manifestPath, "utf8");
  const manifest = JSON.parse(raw);

  if (!includeSidePanel) {
    if (Array.isArray(manifest.permissions)) {
      manifest.permissions = manifest.permissions.filter((p) => p !== "sidePanel");
    }
    delete manifest.side_panel;
  } else {
    manifest.permissions = Array.from(new Set([...(manifest.permissions || []), "sidePanel"]));
    manifest.side_panel = { default_path: "sidepanel.html" };
  }

  await writeFile(manifestPath, JSON.stringify(manifest, null, 2) + "\n", "utf8");
}

run().catch((err) => {
  console.error(err);
  process.exit(1);
});

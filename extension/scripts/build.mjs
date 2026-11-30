import { build } from "vite";
import { resolve, dirname } from "node:path";
import { fileURLToPath } from "node:url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const root = resolve(__dirname, "..");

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
}

run().catch((err) => {
  console.error(err);
  process.exit(1);
});

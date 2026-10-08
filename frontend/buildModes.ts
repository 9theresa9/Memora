/** Demo selection is explicit and never inferred from failed API requests. */
export function buildMode(mode: string) {
  const demo = mode === 'demo';
  return {demo, base: demo ? './' : '/app/', outDir: demo ? 'dist-demo' : 'dist', entry: demo ? '/src/demo.ts' : '/src/main.ts'};
}

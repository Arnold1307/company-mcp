import { readdirSync, readFileSync, statSync } from 'node:fs';
import { join, relative, sep } from 'node:path';

/**
 * Corporate Design: Komponenten verwenden die `--tpr-*`-Variablen aus `src/styles.scss`,
 * keine harten Hex-Werte. Erlaubt ist nur die Token-Datei selbst.
 * Vorlage: ai-learning/frontend/e2e/design-tokens.spec.ts.
 */
const SRC = __dirname;
const ERLAUBT = new Set(['styles.scss']);
const HEX = /#[0-9a-fA-F]{6}\b|#[0-9a-fA-F]{3}\b/g;

function quelldateien(verzeichnis: string): string[] {
  return readdirSync(verzeichnis).flatMap((name: string) => {
    const pfad = join(verzeichnis, name);
    if (statSync(pfad).isDirectory()) return quelldateien(pfad);
    return /\.(ts|html|scss|css)$/.test(name) && !/\.spec\.ts$/.test(name) ? [pfad] : [];
  });
}

describe('Design-Tokens', () => {
  it('keine harten Hex-Farben außerhalb der Token-Datei', () => {
    const verstoesse: string[] = [];
    for (const datei of quelldateien(SRC)) {
      const rel = relative(SRC, datei).split(sep).join('/');
      if (ERLAUBT.has(rel)) continue;
      readFileSync(datei, 'utf8').split('\n').forEach((zeile: string, i: number) => {
        const treffer = zeile.match(HEX);
        if (treffer) verstoesse.push(`${rel}:${i + 1} ${treffer.join(' ')}`);
      });
    }
    // Fehlerliste leer = keine harten Farben; sonst die Fundstellen ausgeben.
    expect(verstoesse).toEqual([]);
  });
});

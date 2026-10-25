export interface DiffLine {
  type: 'added' | 'removed' | 'unchanged';
  lineA?: number;
  lineB?: number;
  text: string;
}

/**
 * Computes a line-by-line diff between two multi-line texts using Longest Common Subsequence (LCS).
 * Returns a list of DiffLine objects with added, removed, or unchanged annotations.
 */
export function computeLineDiff(
  textA: string | null | undefined,
  textB: string | null | undefined,
): DiffLine[] {
  const strA = textA ?? '';
  const strB = textB ?? '';
  const linesA = strA.length > 0 ? strA.split(/\r?\n/) : [];
  const linesB = strB.length > 0 ? strB.split(/\r?\n/) : [];
  const m = linesA.length;
  const n = linesB.length;

  if (m === 0 && n === 0) {
    return [];
  }

  // Fast path for identical content
  if (strA === strB) {
    return linesA.map((line, idx) => ({
      type: 'unchanged',
      lineA: idx + 1,
      lineB: idx + 1,
      text: line,
    }));
  }

  // Standard LCS DP matrix
  const dp: number[][] = Array.from({ length: m + 1 }, () => new Array(n + 1).fill(0));
  for (let i = 0; i < m; i++) {
    for (let j = 0; j < n; j++) {
      if (linesA[i] === linesB[j]) {
        dp[i + 1][j + 1] = dp[i][j] + 1;
      } else {
        dp[i + 1][j + 1] = Math.max(dp[i + 1][j], dp[i][j + 1]);
      }
    }
  }

  // Backtrack from (m, n) to (0, 0)
  const result: DiffLine[] = [];
  let i = m;
  let j = n;
  while (i > 0 || j > 0) {
    if (i > 0 && j > 0 && linesA[i - 1] === linesB[j - 1]) {
      result.unshift({
        type: 'unchanged',
        lineA: i,
        lineB: j,
        text: linesA[i - 1],
      });
      i--;
      j--;
    } else if (j > 0 && (i === 0 || dp[i][j - 1] >= dp[i - 1][j])) {
      result.unshift({
        type: 'added',
        lineB: j,
        text: linesB[j - 1],
      });
      j--;
    } else if (i > 0 && (j === 0 || dp[i][j - 1] < dp[i - 1][j])) {
      result.unshift({
        type: 'removed',
        lineA: i,
        text: linesA[i - 1],
      });
      i--;
    }
  }

  return result;
}

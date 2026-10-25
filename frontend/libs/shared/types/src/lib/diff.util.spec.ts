import { computeLineDiff } from './diff.util';

describe('computeLineDiff', () => {
  it('handles empty inputs', () => {
    expect(computeLineDiff('', '')).toEqual([]);
    expect(computeLineDiff(null, undefined)).toEqual([]);
  });

  it('handles identical multiline texts', () => {
    const text = 'Line 1\nLine 2';
    const diff = computeLineDiff(text, text);
    expect(diff).toEqual([
      { type: 'unchanged', lineA: 1, lineB: 1, text: 'Line 1' },
      { type: 'unchanged', lineA: 2, lineB: 2, text: 'Line 2' },
    ]);
  });

  it('detects added lines when target has more lines', () => {
    const textA = 'A\nB';
    const textB = 'A\nNEW\nB';
    const diff = computeLineDiff(textA, textB);
    expect(diff).toEqual([
      { type: 'unchanged', lineA: 1, lineB: 1, text: 'A' },
      { type: 'added', lineB: 2, text: 'NEW' },
      { type: 'unchanged', lineA: 2, lineB: 3, text: 'B' },
    ]);
  });

  it('detects removed lines when target removes lines', () => {
    const textA = 'A\nOLD\nB';
    const textB = 'A\nB';
    const diff = computeLineDiff(textA, textB);
    expect(diff).toEqual([
      { type: 'unchanged', lineA: 1, lineB: 1, text: 'A' },
      { type: 'removed', lineA: 2, text: 'OLD' },
      { type: 'unchanged', lineA: 3, lineB: 2, text: 'B' },
    ]);
  });

  it('detects modified lines as remove then add', () => {
    const textA = 'Hello World';
    const textB = 'Hello Universe';
    const diff = computeLineDiff(textA, textB);
    expect(diff).toEqual([
      { type: 'removed', lineA: 1, text: 'Hello World' },
      { type: 'added', lineB: 1, text: 'Hello Universe' },
    ]);
  });
});

import { Pipe, PipeTransform, inject } from '@angular/core';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';

function escapeHtml(raw: string): string {
  return raw
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;');
}

function inlineFormat(line: string): string {
  return line
    .replace(/`([^`]+)`/g, '<code class="sk-inline-code">$1</code>')
    .replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
    .replace(/\*([^*]+)\*/g, '<em>$1</em>')
    .replace(/\[([^\]]+)\]\((https?:\/\/[^\s)]+)\)/g, '<a href="$2" target="_blank" rel="noopener noreferrer">$1</a>');
}

@Pipe({
  name: 'safeMarkdown',
  standalone: true,
})
export class SafeMarkdownPipe implements PipeTransform {
  private readonly sanitizer = inject(DomSanitizer);

  transform(markdown: string | null | undefined): SafeHtml {
    if (!markdown) {
      return this.sanitizer.bypassSecurityTrustHtml('');
    }
    const escaped = escapeHtml(markdown);
    const lines = escaped.split(/\r?\n/);
    const out: string[] = [];
    let inCode = false;
    let inList = false;

    const closeList = () => {
      if (inList) {
        out.push('</ul>');
        inList = false;
      }
    };

    for (const line of lines) {
      if (line.startsWith('```')) {
        closeList();
        if (!inCode) {
          inCode = true;
          out.push('<pre class="sk-code-block"><code>');
        } else {
          inCode = false;
          out.push('</code></pre>');
        }
        continue;
      }
      if (inCode) {
        out.push(line + '\n');
        continue;
      }
      if (line.trim() === '---') {
        closeList();
        out.push('<hr class="sk-hr" />');
        continue;
      }
      if (line.startsWith('### ')) {
        closeList();
        out.push(`<h3>${inlineFormat(line.slice(4))}</h3>`);
      } else if (line.startsWith('## ')) {
        closeList();
        out.push(`<h2>${inlineFormat(line.slice(3))}</h2>`);
      } else if (line.startsWith('# ')) {
        closeList();
        out.push(`<h1>${inlineFormat(line.slice(2))}</h1>`);
      } else if (/^[-*]\s+/.test(line.trimStart())) {
        if (!inList) {
          out.push('<ul>');
          inList = true;
        }
        out.push(`<li>${inlineFormat(line.trimStart().replace(/^[-*]\s+/, ''))}</li>`);
      } else if (/^\d+\.\s+/.test(line.trimStart())) {
        if (!inList) {
          out.push('<ul>');
          inList = true;
        }
        out.push(`<li>${inlineFormat(line.trimStart().replace(/^\d+\.\s+/, ''))}</li>`);
      } else if (line.trim() === '') {
        closeList();
      } else {
        closeList();
        out.push(`<p>${inlineFormat(line)}</p>`);
      }
    }
    closeList();
    if (inCode) {
      out.push('</code></pre>');
    }
    return this.sanitizer.bypassSecurityTrustHtml(out.join('\n'));
  }
}

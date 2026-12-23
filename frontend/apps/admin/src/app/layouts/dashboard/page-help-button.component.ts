import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { Router } from '@angular/router';

export interface PageHelp {
  title: string;
  purpose: string;
  steps: string[];
}

const HELP_BY_ROUTE: Array<{ route: RegExp; help: PageHelp }> = [
  {
    route: /^\/login\/?$/,
    help: {
      title: 'Anmelden',
      purpose:
        'Melde dich bei der TPR-Plattform an, um Katalog-Inhalte und Skills zu verwalten.',
      steps: [
        'Melde dich mit deinem Organisationskonto oder einem persönlichen Zugriffstoken an.',
        'Nutze ein Token nur auf einem Gerät, dem du vertraust.',
      ],
    },
  },
  {
    route: /^\/admin\/dashboard\/?$/,
    help: {
      title: 'Dashboard',
      purpose:
        'Das Dashboard fasst den aktuellen Stand deiner Skills und Governance-Aufgaben zusammen.',
      steps: [
        'Prüfe offene Aufgaben und aktuelle Kennzahlen.',
        'Öffne einen Bereich über die Navigation, um die zugehörigen Einträge zu bearbeiten.',
      ],
    },
  },
  {
    route: /^\/admin\/items\/new\/?$/,
    help: {
      title: 'Neues Katalog-Element',
      purpose:
        'Lege ein Tool, einen Prompt oder eine Resource im gemeinsamen Katalog an.',
      steps: [
        'Gib dem Element einen Namen und beschreibe seinen Zweck.',
        'Ergänze Inhalt und Geltungsbereich und speichere den Entwurf.',
      ],
    },
  },
  {
    route: /^\/admin\/items\/[^/]+\/edit\/?$/,
    help: {
      title: 'Katalog-Element bearbeiten',
      purpose:
        'Ändere Inhalt und Metadaten eines vorhandenen Katalog-Elements.',
      steps: [
        'Prüfe Name, Beschreibung und Inhalt.',
        'Speichere die Änderungen als neue Version oder Entwurf.',
      ],
    },
  },
  {
    route: /^\/admin\/items\/[^/]+\/?$/,
    help: {
      title: 'Katalog-Element',
      purpose:
        'Hier siehst du Inhalt, Versionen und Geltungsbereich eines Katalog-Elements.',
      steps: [
        'Prüfe die veröffentlichte Version und ihren Status.',
        'Nutze die verfügbaren Aktionen, um Versionen oder Freigaben zu verwalten.',
      ],
    },
  },
  {
    route: /^\/admin\/items\/?$/,
    help: {
      title: 'Katalog',
      purpose:
        'Durchsuche und verwalte Tools, Prompts und Resources für den wirksamen Agenten-Kontext.',
      steps: [
        'Suche nach einem Namen oder Inhalt.',
        'Öffne ein Element, um Details und Versionen zu sehen, oder lege ein neues an.',
      ],
    },
  },
  {
    route: /^\/admin\/subscriptions\/?$/,
    help: {
      title: 'Abonnements',
      purpose:
        'Lege fest, welche Katalog-Elemente für deinen Benutzerkontext abonniert sind.',
      steps: [
        'Prüfe die verfügbaren Elemente.',
        'Aktiviere oder beende ein Abonnement passend zu deinem Bedarf.',
      ],
    },
  },
  {
    route: /^\/admin\/tokens\/?$/,
    help: {
      title: 'Persönliche API-Tokens',
      purpose:
        'Verwalte persönliche Zugriffstokens für Skripte und MCP-Clients.',
      steps: [
        'Erstelle einen Token mit einem klaren Namen und den benötigten Rechten.',
        'Kopiere den Klartext direkt nach dem Erstellen; später wird er nicht erneut angezeigt.',
      ],
    },
  },
  {
    route: /^\/admin\/service-tokens\/?$/,
    help: {
      title: 'Dienst-Tokens',
      purpose:
        'Verwalte Tokens für Dienste wie SpecLab, ACTOR oder die CI, die Ereignisse dieses Mandanten senden oder lesen.',
      steps: [
        'Lege je Dienst einen eigenen Token an und vergib nur den nötigen Lesezugriff.',
        'Kopiere den Klartext direkt nach dem Erstellen; später wird er nicht erneut angezeigt.',
      ],
    },
  },
  {
    route: /^\/admin\/governance\/?$/,
    help: {
      title: 'Governance',
      purpose:
        'Verwalte Freigabe- und Qualitätsregeln für veröffentlichte Katalog-Inhalte.',
      steps: [
        'Prüfe die geltenden Regeln und Status.',
        'Passe eine Regel nur an, wenn du für diesen Bereich zuständig bist.',
      ],
    },
  },
  {
    route: /^\/admin\/evidence\/?$/,
    help: {
      title: 'Nachweise',
      purpose:
        'Hier prüfst du Nachweise und Prüfergebnisse zu Katalog- und Freigabevorgängen.',
      steps: [
        'Filtere nach Element oder Status.',
        'Öffne einen Nachweis, um Quelle und Ergebnis zu prüfen.',
      ],
    },
  },
  {
    route: /^\/admin\/projects\/?$/,
    help: {
      title: 'Projekte',
      purpose:
        'Verwalte Projekte und ihre MCP-Konfigurationen. Projekte legen fest, welche Inhalte im Projektkontext verfügbar sind.',
      steps: [
        'Öffne ein Projekt, um seine Mitglieder und Einstellungen zu verwalten.',
        'Teile die generierte MCP-Konfiguration nur mit berechtigten Personen.',
      ],
    },
  },
  {
    route: /^\/admin\/members\/?$/,
    help: {
      title: 'Mitglieder',
      purpose:
        'Verwalte Personen und ihre Rollen im aktuellen Mandanten oder Projekt.',
      steps: [
        'Suche die gewünschte Person.',
        'Prüfe vor jeder Rollenänderung, welche Aktionen die Rolle erlaubt.',
      ],
    },
  },
  {
    route: /^\/admin\/audit\/?$/,
    help: {
      title: 'Audit-Protokoll',
      purpose:
        'Das Audit-Protokoll dokumentiert wichtige Änderungen und Governance-Aktionen.',
      steps: [
        'Grenze die Einträge über Filter ein.',
        'Öffne einen Eintrag, um Akteur, Zeitpunkt und Änderung nachzuvollziehen.',
      ],
    },
  },
  {
    route: /^\/admin\/skills\/[^/]+\/?$/,
    help: {
      title: 'Skill-Details',
      purpose:
        'Hier prüfst du den Inhalt, die Versionen und die Freigabe eines Skills.',
      steps: [
        'Lies Beschreibung und Skill-Dateien.',
        'Prüfe Versions- und Scope-Informationen, bevor du den Skill aktivierst oder bewertest.',
      ],
    },
  },
  {
    route: /^\/admin\/skills\/?$/,
    help: {
      title: 'Skill-Katalog',
      purpose:
        'Suche und prüfe Skills, die für deinen Agenten-Kontext freigegeben sind.',
      steps: [
        'Suche nach Thema oder Filter.',
        'Öffne einen Skill, um Inhalt, Versionen und verfügbare Aktionen zu prüfen.',
      ],
    },
  },
  {
    route: /^\/admin\/my-skills\/?$/,
    help: {
      title: 'Meine Skills',
      purpose:
        'Erstelle und bearbeite persönliche Skill-Entwürfe, bevor du sie zur Governance einreichst.',
      steps: [
        'Öffne einen Entwurf oder beginne einen neuen Skill.',
        'Validiere Inhalt und Metadaten und reiche einen fertigen Entwurf zur Prüfung ein.',
      ],
    },
  },
  {
    route: /^\/admin\/discover\/?$/,
    help: {
      title: 'Repository entdecken',
      purpose:
        'Analysiere ein Repository nach wiederverwendbaren Anleitungen und Skills.',
      steps: [
        'Gib ein Repository an, auf das du zugreifen darfst.',
        'Prüfe die vorgeschlagenen Inhalte, bevor du einen Skill-Entwurf übernimmst.',
      ],
    },
  },
  {
    route: /^\/admin\/evals\/?$/,
    help: {
      title: 'Eval Lab',
      purpose:
        'Vergleiche Skill-Varianten anhand derselben Testfälle und prüfe ihre Ergebnisse.',
      steps: [
        'Wähle die Varianten und Testfälle aus.',
        'Starte den Vergleich und prüfe Qualität sowie Lauf-Historie vor einer Freigabe.',
      ],
    },
  },
  {
    route: /^\/admin\/proposals\/?$/,
    help: {
      title: 'Regelvorschläge',
      purpose:
        'Prüfe aus Ereignissen abgeleitete Regelvorschläge und entscheide, ob sie übernommen werden.',
      steps: [
        'Lies den Vorschlag und den zugehörigen Kontext.',
        'Genehmige oder lehne ihn mit einer nachvollziehbaren Begründung ab.',
      ],
    },
  },
  {
    route: /^\/admin\/submissions(?:\/[^/]+)?\/?$/,
    help: {
      title: 'Einreichungen',
      purpose:
        'Hier werden Skill-Einreichungen geprüft und durch Qualitäts- und Freigabeschritte geführt.',
      steps: [
        'Öffne eine Einreichung und prüfe Inhalt sowie Prüfergebnisse.',
        'Triff deine Review-Entscheidung; Autorinnen und Autoren dürfen ihre eigene Einreichung nicht freigeben.',
      ],
    },
  },
  {
    route: /^\/admin\/installations\/?$/,
    help: {
      title: 'Installationen',
      purpose:
        'Verwalte, welche Skills in den jeweiligen Projekt-Scopes installiert und verfügbar sind.',
      steps: [
        'Wähle einen Projekt-Scope.',
        'Prüfe Version und Status, bevor du Installationen änderst.',
      ],
    },
  },
  {
    route: /^\/admin\/notifications\/?$/,
    help: {
      title: 'Benachrichtigungen',
      purpose:
        'Hier findest du aktuelle Hinweise zu Freigaben, Installationen und anderen Vorgängen.',
      steps: [
        'Öffne eine Benachrichtigung, um zum betroffenen Vorgang zu wechseln.',
        'Prüfe offene Hinweise regelmäßig.',
      ],
    },
  },
  {
    route: /^\/admin\/ai-governance\/?$/,
    help: {
      title: 'KI-Governance',
      purpose:
        'Verwalte KI-Routen, Budgets und Datenleitplanken für die unterschiedlichen Plattform-Zwecke.',
      steps: [
        'Prüfe Zweck, Modellroute und Budget gemeinsam.',
        'Ändere produktive Grenzen nur, wenn du die Folgen für Datenfluss und Kosten geprüft hast.',
      ],
    },
  },
];

export function getPageHelp(path: string): PageHelp {
  const normalized = path.split(/[?#]/, 1)[0].replace(/\/+$/, '') || '/';
  return (
    HELP_BY_ROUTE.find(({ route }) => route.test(normalized))?.help ?? {
      title: 'Seite nicht gefunden',
      purpose: 'Diese Adresse gehört zu keiner verfügbaren Verwaltungsseite.',
      steps: [
        'Nutze die Navigation, um zum Dashboard oder zu einem verfügbaren Bereich zurückzukehren.',
      ],
    }
  );
}

@Component({
  selector: 'app-page-help-button',
  standalone: true,
  imports: [CommonModule],
  template: `
    <button
      class="help-button"
      type="button"
      aria-label="Hilfe zu dieser Seite"
      title="Hilfe zu dieser Seite"
      (click)="open($event, helpDialog)"
    >
      <span aria-hidden="true">?</span>
    </button>
    <dialog
      #helpDialog
      class="help-dialog"
      aria-labelledby="help-title"
      aria-describedby="help-purpose"
      (close)="restoreFocus()"
    >
      <div class="help-dialog__header">
        <h2 id="help-title">{{ help.title }}</h2>
        <button
          type="button"
          class="help-dialog__close"
          aria-label="Hilfe schließen"
          (click)="helpDialog.close()"
        >
          ×
        </button>
      </div>
      <p id="help-purpose">{{ help.purpose }}</p>
      <h3>So geht's</h3>
      <ol>
        @for (step of help.steps; track step) {
          <li>{{ step }}</li>
        }
      </ol>
    </dialog>
  `,
  styles: [
    `
      :host {
        display: inline-flex;
      }
      .help-button {
        display: inline-grid;
        place-items: center;
        width: 44px;
        height: 44px;
        border: 1px solid var(--tpr-border);
        border-radius: 50%;
        background: var(--tpr-surface);
        color: var(--tpr-fg);
        font: inherit;
        font-size: 1.15rem;
        font-weight: 700;
        cursor: pointer;
      }
      .help-button:hover {
        background: var(--tpr-surface-raised, var(--tpr-bg));
      }
      .help-button:focus-visible,
      .help-dialog__close:focus-visible {
        outline: 3px solid var(--tpr-accent);
        outline-offset: 3px;
      }
      .help-dialog {
        position: fixed;
        inset: 50% auto auto 50%;
        transform: translate(-50%, -50%);
        width: min(32rem, calc(100vw - 2rem));
        max-height: min(80vh, 42rem);
        overflow: auto;
        margin: 0;
        padding: 1.5rem;
        border: 1px solid var(--tpr-border);
        border-radius: 0.75rem;
        background: var(--tpr-surface);
        color: var(--tpr-fg);
        box-shadow: var(--tpr-shadow, 0 1rem 3rem #0005);
      }
      .help-dialog::backdrop {
        background: rgb(15 23 42 / 60%);
      }
      .help-dialog__header {
        display: flex;
        justify-content: space-between;
        align-items: flex-start;
        gap: 1rem;
      }
      h2 {
        margin: 0;
        font-size: 1.25rem;
      }
      h3 {
        margin: 1.25rem 0 0.4rem;
        font-size: 1rem;
      }
      p,
      li {
        line-height: 1.55;
      }
      ol {
        margin: 0;
        padding-left: 1.4rem;
      }
      li {
        padding-left: 0.2rem;
        margin-block: 0.35rem;
      }
      .help-dialog__close {
        flex: 0 0 2.75rem;
        width: 2.75rem;
        height: 2.75rem;
        border: 0;
        border-radius: 50%;
        background: transparent;
        color: inherit;
        font-size: 1.75rem;
        cursor: pointer;
      }
      .help-dialog__close:hover {
        background: var(--tpr-bg);
      }
    `,
  ],
})
export class PageHelpButtonComponent {
  private readonly router = inject(Router);
  private opener: HTMLElement | null = null;

  get help(): PageHelp {
    return getPageHelp(this.router.url || '/login');
  }

  open(event: MouseEvent, dialog: HTMLDialogElement): void {
    this.opener = event.currentTarget as HTMLElement;
    dialog.showModal();
  }

  restoreFocus(): void {
    this.opener?.focus();
    this.opener = null;
  }
}

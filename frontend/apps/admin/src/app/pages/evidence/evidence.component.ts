import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { toApiError } from '@tpr/shared/api';
import {
  EvidenceDocument,
  EvidenceDownloadLinks,
  EvidenceReleaseSummary,
  EvidenceStatus,
} from './evidence.model';
import { EvidenceService } from './evidence.service';

/** Releases of one project, newest first. */
export interface EvidenceProjectGroup {
  projectSlug: string;
  releases: EvidenceReleaseSummary[];
}

/**
 * Release evidence per project (WS-06 A-8). Each release shows a traffic light
 * (vollständig / mit Lücken), its download links and, on demand, the gaps named
 * in the JSON document.
 */
@Component({
  selector: 'app-evidence',
  standalone: true,
  imports: [CommonModule],
  templateUrl: './evidence.component.html',
  styleUrls: ['./evidence.component.scss'],
})
export class EvidenceComponent implements OnInit {
  private readonly evidence = inject(EvidenceService);

  readonly releases = signal<EvidenceReleaseSummary[]>([]);
  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  /** True when the list endpoint answers 404, i.e. the backend has not shipped it yet. */
  readonly unavailable = signal(false);

  readonly groups = computed<EvidenceProjectGroup[]>(() => groupByProject(this.releases()));

  readonly openReleaseId = signal<string | null>(null);
  readonly detail = signal<EvidenceDocument | null>(null);
  readonly detailLoading = signal(false);
  readonly detailError = signal<string | null>(null);

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.unavailable.set(false);
    this.evidence.listReleases().subscribe({
      next: (releases) => {
        this.releases.set(releases);
        this.loading.set(false);
      },
      error: (err: HttpErrorResponse) => {
        this.loading.set(false);
        if (err.status === 404) {
          this.unavailable.set(true);
        } else {
          this.error.set(toApiError(err).message);
        }
      },
    });
  }

  /** Opens the gap list of a release, or closes it when it is already open. */
  toggleDetails(releaseId: string): void {
    if (this.openReleaseId() === releaseId) {
      this.openReleaseId.set(null);
      this.detail.set(null);
      return;
    }
    this.openReleaseId.set(releaseId);
    this.detail.set(null);
    this.detailError.set(null);
    this.detailLoading.set(true);
    this.evidence.getRelease(releaseId).subscribe({
      next: (doc) => {
        this.detail.set(doc);
        this.detailLoading.set(false);
      },
      error: (err) => {
        this.detailLoading.set(false);
        this.detailError.set(toApiError(err).message);
      },
    });
  }

  links(releaseId: string): EvidenceDownloadLinks {
    return this.evidence.downloadLinks(releaseId);
  }

  statusLabel(status: EvidenceStatus): string {
    return status === 'complete' ? 'vollständig' : 'mit Lücken';
  }
}

/** Groups by project in order of first appearance; releases newest first. */
function groupByProject(releases: EvidenceReleaseSummary[]): EvidenceProjectGroup[] {
  const groups = new Map<string, EvidenceReleaseSummary[]>();
  for (const release of releases) {
    const projectSlug = release.projectSlug ?? 'Nicht zugeordnet';
    const list = groups.get(projectSlug) ?? [];
    list.push(release);
    groups.set(projectSlug, list);
  }
  return [...groups.entries()].map(([projectSlug, items]) => ({
    projectSlug,
    releases: [...items].sort((a, b) => b.builtAt.localeCompare(a.builtAt)),
  }));
}

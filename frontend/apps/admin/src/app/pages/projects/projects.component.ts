import { Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterModule } from '@angular/router';
import { ProjectService, toApiError } from '@tpr/shared/api';
import { AuthService } from '@tpr/shared/auth';
import { Project, ResolvedMcpItem } from '@tpr/shared/types';

@Component({
  selector: 'app-projects',
  standalone: true,
  imports: [CommonModule, RouterModule],
  templateUrl: './projects.component.html',
  styleUrls: ['./projects.component.scss'],
})
export class ProjectsComponent implements OnInit {
  private readonly projectService = inject(ProjectService);
  private readonly authService = inject(AuthService);

  readonly projects = signal<Project[]>([]);
  readonly loading = signal(true);
  readonly error = signal<string | null>(null);

  // Selected project for MCP snippet
  readonly selectedProjectForSnippet = signal<Project | null>(null);
  readonly snippetCopied = signal(false);

  // Effective MCP Set Simulator state
  readonly previewProjectSlug = signal<string | null>(null);
  readonly previewItems = signal<ResolvedMcpItem[]>([]);
  readonly previewLoading = signal(false);
  readonly previewError = signal<string | null>(null);
  readonly previewOpen = signal(false);

  ngOnInit(): void {
    this.loadProjects();
  }

  loadProjects(): void {
    this.loading.set(true);
    this.error.set(null);

    // Default tenant slug in TPR is "papplic"
    const tenantSlug = 'papplic';

    this.projectService.list(tenantSlug).subscribe({
      next: (projects) => {
        this.projects.set(projects);
        this.loading.set(false);
      },
      error: (err) => {
        // Fallback to user's assigned projects from auth profile if tenant endpoint restricted
        const fallbackProjects = this.authService.currentUser()?.projects?.map((p) => ({
          id: p.id,
          slug: p.slug,
          name: p.name,
        })) ?? [];

        if (fallbackProjects.length > 0) {
          this.projects.set(fallbackProjects);
          this.loading.set(false);
        } else {
          this.loading.set(false);
          this.error.set(toApiError(err).message);
        }
      },
    });
  }

  getUserRoleForProject(projectId: string): string | null {
    const user = this.authService.currentUser();
    const match = user?.projects?.find((p) => p.id === projectId);
    return match?.role ?? null;
  }

  openMcpSnippet(project: Project): void {
    this.selectedProjectForSnippet.set(project);
    this.snippetCopied.set(false);
  }

  closeMcpSnippet(): void {
    this.selectedProjectForSnippet.set(null);
    this.snippetCopied.set(false);
  }

  openEffectivePreview(projectSlug: string | null): void {
    this.previewProjectSlug.set(projectSlug);
    this.previewOpen.set(true);
    this.previewLoading.set(true);
    this.previewError.set(null);

    this.projectService.resolveEffectiveSet(projectSlug).subscribe({
      next: (items) => {
        this.previewItems.set(items);
        this.previewLoading.set(false);
      },
      error: (err) => {
        this.previewLoading.set(false);
        this.previewError.set(toApiError(err).message);
      },
    });
  }

  closeEffectivePreview(): void {
    this.previewOpen.set(false);
    this.previewError.set(null);
  }

  getSnippet(project: Project): string {
    const config = {
      mcpServers: {
        [`tpr-${project.slug}`]: {
          command: 'npx',
          args: ['-y', '@tpr/client', '--project', project.slug],
          env: {
            TPR_SERVER_URL: 'http://localhost:8080',
            TPR_API_KEY: 'ccr_live_YOUR_TOKEN_HERE',
          },
        },
      },
    };
    return JSON.stringify(config, null, 2);
  }

  copySnippet(project: Project): void {
    const text = this.getSnippet(project);
    if (navigator?.clipboard?.writeText) {
      navigator.clipboard.writeText(text).then(() => {
        this.snippetCopied.set(true);
        setTimeout(() => this.snippetCopied.set(false), 3000);
      });
    } else {
      this.snippetCopied.set(true);
    }
  }
}

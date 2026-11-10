import { CommonModule } from '@angular/common';
import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { RouterModule } from '@angular/router';
import { ProjectService, TokenService } from '@tpr/shared/api';
import { createProjectSnippet, Project } from '@tpr/shared/types';

const DISMISSED_KEY = 'tpr.onboarding.dismissed';

@Component({
  selector: 'app-getting-started',
  standalone: true,
  imports: [CommonModule, RouterModule],
  templateUrl: './getting-started.component.html',
  styleUrl: './getting-started.component.scss',
})
export class GettingStartedComponent implements OnInit {
  private readonly tokenService = inject(TokenService);
  private readonly projectService = inject(ProjectService);

  readonly dismissed = signal(localStorage.getItem(DISMISSED_KEY) === 'true');
  readonly hasToken = signal(false);
  readonly projects = signal<Project[]>([]);
  readonly selectedProjectId = signal('');
  readonly selectedProject = computed(() => this.projects().find((project) => project.id === this.selectedProjectId()) ?? null);
  readonly snippet = computed(() => {
    const project = this.selectedProject();
    return project ? createProjectSnippet(project.slug) : '';
  });
  readonly copied = signal(false);

  ngOnInit(): void {
    this.tokenService.list().subscribe({ next: (tokens) => this.hasToken.set(tokens.length > 0) });
    this.projectService.list('papplic').subscribe({
      next: (projects) => {
        this.projects.set(projects);
        if (projects.length > 0 && !this.selectedProjectId()) this.selectedProjectId.set(projects[0].id);
      },
      error: () => this.projects.set([]),
    });
  }

  dismiss(): void {
    localStorage.setItem(DISMISSED_KEY, 'true');
    this.dismissed.set(true);
  }

  copySnippet(): void {
    const text = this.snippet();
    if (!text) return;
    if (navigator?.clipboard?.writeText) {
      navigator.clipboard.writeText(text).then(() => this.copied.set(true));
    } else {
      this.copied.set(true);
    }
  }
}

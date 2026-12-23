import { Component, computed, inject, signal, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterModule } from '@angular/router';
import { HttpClient } from '@angular/common/http';
import { ItemService, API_CONFIG } from '@tpr/shared/api';
import { AuthService } from '@tpr/shared/auth';
import { TprItem } from '@tpr/shared/types';
import { GettingStartedComponent } from '../../components/getting-started/getting-started.component';

interface ActivityEntry {
  itemId: string;
  itemName: string;
  eventCount: number;
}

/**
 * Admin landing page.
 *
 * Three sections:
 * - Section A: My Recent Activity — top-5 items by event count (self-scoped)
 * - Section B: MCP Overview — stat tiles grouped by scope (TENANT / PROJECT / USER)
 * - Section C: My Groups — clickable project-membership chips
 */
@Component({
  selector: 'app-dashboard',
  standalone: true,
  imports: [CommonModule, RouterModule, GettingStartedComponent],
  templateUrl: './dashboard.component.html',
  styleUrl: './dashboard.component.scss',
})
export class DashboardComponent implements OnInit {
  private readonly itemService = inject(ItemService);
  private readonly authService = inject(AuthService);
  private readonly http = inject(HttpClient);
  private readonly apiConfig = inject(API_CONFIG);

  readonly currentUser = computed(() => this.authService.currentUser());

  // --- Section A: My Activity ------------------------------------------
  readonly activity = signal<ActivityEntry[]>([]);
  readonly activityLoading = signal(false);
  readonly activityError = signal<string | null>(null);

  // --- Section B: MCP counts -------------------------------------------
  readonly allItems = signal<TprItem[]>([]);
  readonly itemsLoading = signal(false);
  readonly itemsError = signal(false);

  readonly companyCount = computed(() =>
    this.allItems().filter(i => i.scopeType === 'TENANT').length
  );
  readonly groupCount = computed(() =>
    this.allItems().filter(i => i.scopeType === 'PROJECT').length
  );
  readonly myMcpCount = computed(() => {
    const userId = this.currentUser()?.userId;
    return this.allItems().filter(i => i.scopeType === 'USER' && i.scopeId === userId).length;
  });

  ngOnInit(): void {
    this.loadActivity();
    this.loadItems();
  }

  private loadActivity(): void {
    this.activityLoading.set(true);
    this.activityError.set(null);
    this.http
      .get<ActivityEntry[]>(
        `${this.apiConfig.backendUrl}/api/v1/analytics/user-activity?limit=5`,
        { withCredentials: true }
      )
      .subscribe({
        next: (data) => {
          this.activity.set(data);
          this.activityLoading.set(false);
        },
        error: () => {
          this.activityError.set('Could not load activity.');
          this.activityLoading.set(false);
        },
      });
  }

  loadItems(): void {
    this.itemsLoading.set(true);
    this.itemsError.set(false);
    this.itemService.list().subscribe({
      next: (items) => {
        this.allItems.set(items);
        this.itemsLoading.set(false);
      },
      error: () => {
        this.itemsError.set(true);
        this.itemsLoading.set(false);
      },
    });
  }
}

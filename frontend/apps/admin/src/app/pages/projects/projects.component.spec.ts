import { ComponentFixture, TestBed } from '@angular/core/testing';
import { RouterTestingModule } from '@angular/router/testing';
import { signal } from '@angular/core';
import { of } from 'rxjs';
import { ProjectService } from '@tpr/shared/api';
import { AuthService } from '@tpr/shared/auth';
import { Project, UserProfile } from '@tpr/shared/types';
import { ProjectsComponent } from './projects.component';

describe('ProjectsComponent', () => {
  let fixture: ComponentFixture<ProjectsComponent>;
  let component: ProjectsComponent;
  let projectService: { list: jest.Mock };
  let currentUser: ReturnType<typeof signal<UserProfile | null>>;

  const sampleProject: Project = {
    id: 'proj-1',
    slug: 'demo-shop',
    name: 'Demo Shop',
  };

  beforeEach(async () => {
    projectService = {
      list: jest.fn().mockReturnValue(of([sampleProject])),
    };
    currentUser = signal<UserProfile | null>({
      userId: 'user-1',
      tenantId: 'tenant-1',
      username: 'alice',
      authType: 'oauth2',
      authorities: ['ROLE_USER'],
      projects: [
        {
          id: 'proj-1',
          slug: 'demo-shop',
          name: 'Demo Shop',
          role: 'EDITOR',
        },
      ],
    });

    await TestBed.configureTestingModule({
      imports: [ProjectsComponent, RouterTestingModule],
      providers: [
        { provide: ProjectService, useValue: projectService },
        { provide: AuthService, useValue: { currentUser } },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ProjectsComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('loads projects on init and renders card', () => {
    expect(projectService.list).toHaveBeenCalledWith('papplic');
    expect(component.projects().length).toBe(1);

    const card = fixture.nativeElement.querySelector('.project-card');
    expect(card).not.toBeNull();
    expect(card.textContent).toContain('Demo Shop');
    expect(card.textContent).toContain('demo-shop');
    expect(card.textContent).toContain('EDITOR');
  });

  it('opens and closes MCP snippet dialog', () => {
    component.openMcpSnippet(sampleProject);
    fixture.detectChanges();

    expect(component.selectedProjectForSnippet()).toEqual(sampleProject);
    const dialog = fixture.nativeElement.querySelector('.modal-dialog');
    expect(dialog).not.toBeNull();
    expect(dialog.textContent).toContain('MCP Client Configuration: Demo Shop');

    component.closeMcpSnippet();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.modal-dialog')).toBeNull();
  });

  it('generates correct MCP snippet json', () => {
    const snippet = component.getSnippet(sampleProject);
    expect(snippet).toContain('tpr-demo-shop');
    expect(snippet).toContain('--project');
    expect(snippet).toContain('demo-shop');
  });
});

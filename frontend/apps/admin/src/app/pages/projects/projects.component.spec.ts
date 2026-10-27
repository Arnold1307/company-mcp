import { ComponentFixture, TestBed } from '@angular/core/testing';
import { RouterTestingModule } from '@angular/router/testing';
import { signal } from '@angular/core';
import { of } from 'rxjs';
import { ProjectService } from '@tpr/shared/api';
import { AuthService } from '@tpr/shared/auth';
import { Project, ResolvedMcpItem, UserProfile } from '@tpr/shared/types';
import { ProjectsComponent } from './projects.component';

describe('ProjectsComponent', () => {
  let fixture: ComponentFixture<ProjectsComponent>;
  let component: ProjectsComponent;
  let projectService: { list: jest.Mock; create: jest.Mock; resolveEffectiveSet: jest.Mock };
  let currentUser: ReturnType<typeof signal<UserProfile | null>>;

  const sampleProject: Project = {
    id: 'proj-1',
    slug: 'demo-shop',
    name: 'Demo Shop',
  };

  const sampleResolved: ResolvedMcpItem[] = [
    {
      itemId: 'item-1',
      name: 'code-formatter',
      displayName: 'Code Formatter',
      description: 'Project formatter override',
      type: 'TOOL',
      scopeType: 'PROJECT',
      versionNumber: '1.2.0',
      contentType: 'TOOL_DEFINITION',
    },
  ];

  beforeEach(async () => {
    projectService = {
      list: jest.fn().mockReturnValue(of([sampleProject])),
      create: jest.fn().mockReturnValue(of({ id: 'proj-2', slug: 'new-proj', name: 'New Project' })),
      resolveEffectiveSet: jest.fn().mockReturnValue(of(sampleResolved)),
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

  it('hides project creation for EDITOR and creates then reloads for ADMIN', () => {
    expect(fixture.nativeElement.querySelector('[data-testid="create-project-btn"]')).toBeNull();

    const editor = currentUser();
    if (editor) currentUser.set({ ...editor, role: 'ADMIN', authorities: ['ROLE_ADMIN'] });
    fixture.detectChanges();
    const createButton = fixture.nativeElement.querySelector('[data-testid="create-project-btn"]') as HTMLButtonElement;
    expect(createButton).not.toBeNull();
    createButton.click();
    fixture.detectChanges();

    component.newProjectSlug = 'new-proj';
    component.newProjectName = 'New Project';
    component.createProject();

    expect(projectService.create).toHaveBeenCalledWith('papplic', { slug: 'new-proj', name: 'New Project' });
    expect(projectService.list).toHaveBeenCalledTimes(2);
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

  it('loads and renders effective MCP set preview for a project', () => {
    component.openEffectivePreview('demo-shop');
    fixture.detectChanges();

    expect(projectService.resolveEffectiveSet).toHaveBeenCalledWith('demo-shop');
    expect(component.previewOpen()).toBe(true);
    expect(component.previewItems()).toEqual(sampleResolved);

    const panel = fixture.nativeElement.querySelector('[data-testid="effective-preview-panel"]');
    expect(panel).not.toBeNull();
    expect(panel.textContent).toContain('Code Formatter');
    expect(panel.textContent).toContain('Won by PROJECT');

    component.closeEffectivePreview();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('[data-testid="effective-preview-panel"]')).toBeNull();
  });
});

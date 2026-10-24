import { TestBed } from '@angular/core/testing';
import {
  HttpClientTestingModule,
  HttpTestingController,
} from '@angular/common/http/testing';
import { Project } from '@tpr/shared/types';
import { ProjectService } from './project.service';
import { API_CONFIG } from '../api.config';

describe('ProjectService', () => {
  let service: ProjectService;
  let httpMock: HttpTestingController;
  const backendUrl = 'http://localhost:8080';

  const sampleProject: Project = {
    id: 'proj-123',
    slug: 'demo-shop',
    name: 'Demo Shop',
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [HttpClientTestingModule],
      providers: [
        ProjectService,
        { provide: API_CONFIG, useValue: { backendUrl } },
      ],
    });
    service = TestBed.inject(ProjectService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('lists projects for tenant', () => {
    let result: Project[] | undefined;
    service.list('papplic').subscribe((projects) => (result = projects));

    const req = httpMock.expectOne(`${backendUrl}/api/v1/tenants/papplic/projects`);
    expect(req.request.method).toBe('GET');
    req.flush([sampleProject]);

    expect(result).toEqual([sampleProject]);
  });

  it('fetches single project by slug', () => {
    let result: Project | undefined;
    service.get('papplic', 'demo-shop').subscribe((proj) => (result = proj));

    const req = httpMock.expectOne(
      `${backendUrl}/api/v1/tenants/papplic/projects/demo-shop`,
    );
    expect(req.request.method).toBe('GET');
    req.flush(sampleProject);

    expect(result).toEqual(sampleProject);
  });
});

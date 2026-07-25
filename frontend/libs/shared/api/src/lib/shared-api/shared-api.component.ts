import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';

@Component({
  selector: 'lib-shared-api',
  standalone: true,
  imports: [CommonModule],
  templateUrl: './shared-api.component.html',
  styleUrl: './shared-api.component.scss',
})
export class SharedApiComponent {}

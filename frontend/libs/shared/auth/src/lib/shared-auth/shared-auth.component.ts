import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';

@Component({
  selector: 'lib-shared-auth',
  standalone: true,
  imports: [CommonModule],
  templateUrl: './shared-auth.component.html',
  styleUrl: './shared-auth.component.scss',
})
export class SharedAuthComponent {}

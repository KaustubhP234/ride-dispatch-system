import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { CommonModule } from '@angular/common';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { debounceTime, startWith, switchMap } from 'rxjs';

import { TripService } from '../../../core/services/trip.service';
import { FareEstimateResponse } from '../../../core/models/trip.model';

/**
 * NOTE: pickup/dropoff coordinates here are hardcoded placeholders. A real
 * implementation would geocode the typed addresses (e.g. via a maps
 * provider's Places/Geocoding API) to get lat/lng - out of scope for this
 * challenge, so we just use fixed San Francisco coordinates so the fare
 * estimate + trip request endpoints have something valid to work with.
 */
const PLACEHOLDER_PICKUP = { lat: 37.7749, lng: -122.4194 };
const PLACEHOLDER_DROPOFF = { lat: 37.7849, lng: -122.4094 };

@Component({
  selector: 'app-request-ride',
  standalone: true,
  imports: [
    CommonModule,
    ReactiveFormsModule,
    MatCardModule,
    MatFormFieldModule,
    MatInputModule,
    MatButtonModule,
    MatIconModule,
    MatProgressSpinnerModule
  ],
  templateUrl: './request-ride.component.html',
  styleUrl: './request-ride.component.scss'
})
export class RequestRideComponent implements OnInit {
  private readonly destroyRef = inject(DestroyRef);

  readonly form = this.fb.group({
    pickupAddress: ['', [Validators.required]],
    dropoffAddress: ['', [Validators.required]]
  });

  readonly fareEstimate = signal<FareEstimateResponse | null>(null);
  readonly submitting = signal(false);
  readonly submitError = signal<string | null>(null);

  constructor(
    private fb: FormBuilder,
    private tripService: TripService,
    private router: Router
  ) {}

  ngOnInit(): void {
    // H3 fix: previously fired one estimateFare call in ngOnInit and never
    // subscribed again, so editing either address field after that first
    // load never refreshed the preview. This now re-estimates on every form
    // change (debounced), which is the correct reactive pattern - though
    // worth being explicit about what it does and doesn't fix today:
    // PLACEHOLDER_PICKUP/DROPOFF below are fixed coordinates (geocoding is
    // out of scope per the original design note), so the *numeric* estimate
    // won't actually change as you type yet. What this fixes is the
    // architecture: the estimate now genuinely reacts to the form instead of
    // firing once and going stale, so wiring in real geocoded coordinates
    // later is a drop-in change rather than another reactivity bug to find.
    this.form.valueChanges
      .pipe(
        startWith(this.form.getRawValue()),
        debounceTime(400),
        switchMap(() =>
          this.tripService.estimateFare({
            pickupLat: PLACEHOLDER_PICKUP.lat,
            pickupLng: PLACEHOLDER_PICKUP.lng,
            dropoffLat: PLACEHOLDER_DROPOFF.lat,
            dropoffLng: PLACEHOLDER_DROPOFF.lng
          })
        ),
        takeUntilDestroyed(this.destroyRef)
      )
      .subscribe((estimate) => this.fareEstimate.set(estimate));
  }

  submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    this.submitting.set(true);
    this.submitError.set(null);

    const raw = this.form.getRawValue();

    this.tripService
      .requestTrip({
        pickupLat: PLACEHOLDER_PICKUP.lat,
        pickupLng: PLACEHOLDER_PICKUP.lng,
        pickupAddress: raw.pickupAddress!,
        dropoffLat: PLACEHOLDER_DROPOFF.lat,
        dropoffLng: PLACEHOLDER_DROPOFF.lng,
        dropoffAddress: raw.dropoffAddress!
      })
      .subscribe({
        next: (trip) => {
          this.submitting.set(false);
          this.router.navigate(['/trips', trip.id]);
        },
        // H4 fix: previously had no error handler at all, so a backend
        // rejection left submitting() stuck true forever with no feedback -
        // the button stayed disabled/spinning and the rider had no way to
        // retry without reloading the page.
        error: (err) => {
          this.submitting.set(false);
          this.submitError.set(err?.error?.message ?? 'Could not request a ride right now. Please try again.');
        }
      });
  }
}

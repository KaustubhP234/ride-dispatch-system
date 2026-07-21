import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { CommonModule } from '@angular/common';
import { Router } from '@angular/router';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatButtonModule } from '@angular/material/button';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { MatSlideToggleModule, MatSlideToggleChange } from '@angular/material/slide-toggle';
import { MatSnackBar } from '@angular/material/snack-bar';
import { catchError, interval, of, startWith, switchMap } from 'rxjs';

import { TripService } from '../../../core/services/trip.service';
import { DriverService } from '../../../core/services/driver.service';
import { Trip } from '../../../core/models/trip.model';
import { DriverProfile, DriverStatus } from '../../../core/models/driver.model';
import { formatTripTimestamp } from '../../../core/utils/date-format.util';

const POLL_INTERVAL_MS = 8000;

/**
 * Driver-facing "incoming trip request" page (C4 implementation).
 *
 * Behavior:
 *  - Loads the driver's own profile first, so we know their current
 *    AVAILABLE/OFFLINE/ON_TRIP status and can show an online/offline toggle
 *    (there was previously no UI anywhere in the app for a driver to change
 *    this - DriverService.updateAvailability existed but nothing called it).
 *  - While the driver is AVAILABLE, polls GET /api/trips/requests every 8s
 *    for REQUESTED trips and renders them as actionable cards.
 *  - Polling stops automatically while OFFLINE/ON_TRIP (nothing useful to
 *    show), and is torn down via takeUntilDestroyed so navigating away
 *    doesn't leave an interval running in the background (flagged as a risk
 *    to watch for in the Step 3 audit - this closes that out).
 *  - Accept can lose a race to another driver (the trip may no longer be
 *    REQUESTED by the time this request lands) - that's handled as an
 *    expected, not exceptional, outcome: show a snackbar and refresh the
 *    list rather than treating it as an error state.
 *
 * Not yet geo-filtered by driver proximity - see the TripController TODO on
 * GET /api/trips/requests for why that's a reasonable follow-up rather than
 * part of this pass.
 */
@Component({
  selector: 'app-incoming-request',
  standalone: true,
  imports: [
    CommonModule,
    MatCardModule,
    MatIconModule,
    MatButtonModule,
    MatProgressSpinnerModule,
    MatSlideToggleModule
  ],
  templateUrl: './incoming-request.component.html',
  styleUrl: './incoming-request.component.scss'
})
export class IncomingRequestComponent implements OnInit {
  private readonly destroyRef = inject(DestroyRef);

  readonly loadingProfile = signal(true);
  readonly driverProfile = signal<DriverProfile | null>(null);
  readonly togglingAvailability = signal(false);

  readonly loadingRequests = signal(true);
  readonly requests = signal<Trip[]>([]);
  readonly acceptingTripId = signal<number | null>(null);

  readonly formatTimestamp = formatTripTimestamp;

  constructor(
    private tripService: TripService,
    private driverService: DriverService,
    private router: Router,
    private snackBar: MatSnackBar
  ) {}

  ngOnInit(): void {
    this.driverService.getMyDriverProfile().subscribe({
      next: (profile) => {
        this.driverProfile.set(profile);
        this.loadingProfile.set(false);
        this.startPolling();
      },
      error: () => {
        this.loadingProfile.set(false);
        this.loadingRequests.set(false);
        this.snackBar.open('Could not load your driver profile.', 'Dismiss', { duration: 5000 });
      }
    });
  }

  toggleAvailability(event: MatSlideToggleChange): void {
    const nextStatus: DriverStatus = event.checked ? 'AVAILABLE' : 'OFFLINE';
    this.togglingAvailability.set(true);

    this.driverService.updateAvailability({ status: nextStatus }).subscribe({
      next: (profile) => {
        this.driverProfile.set(profile);
        this.togglingAvailability.set(false);
        if (nextStatus !== 'AVAILABLE') {
          this.requests.set([]);
        }
      },
      error: () => {
        this.togglingAvailability.set(false);
        this.snackBar.open('Could not update your availability. Please try again.', 'Dismiss', { duration: 5000 });
      }
    });
  }

  acceptRequest(trip: Trip): void {
    this.acceptingTripId.set(trip.id);

    this.tripService.acceptTrip(trip.id).subscribe({
      next: (accepted) => {
        this.acceptingTripId.set(null);
        this.router.navigate(['/trips', accepted.id]);
      },
      error: (err) => {
        this.acceptingTripId.set(null);
        // Most likely cause: another driver accepted this trip first (409).
        // Not a real error from the driver's point of view - just drop it
        // from the list and let them pick a different request.
        this.requests.update((list) => list.filter((t) => t.id !== trip.id));
        const message = err?.error?.message ?? 'This request is no longer available.';
        this.snackBar.open(message, 'Dismiss', { duration: 5000 });
      }
    });
  }

  private startPolling(): void {
    interval(POLL_INTERVAL_MS)
      .pipe(
        startWith(0),
        switchMap(() => {
          if (this.driverProfile()?.status !== 'AVAILABLE') {
            return of(null);
          }
          return this.tripService.getIncomingRequests(0, 20).pipe(
            catchError(() => {
              // Don't let a single failed poll kill the interval - just skip
              // this tick and try again on the next one.
              return of(null);
            })
          );
        }),
        takeUntilDestroyed(this.destroyRef)
      )
      .subscribe((page) => {
        this.loadingRequests.set(false);
        if (page) {
          this.requests.set(page.content);
        }
      });
  }
}

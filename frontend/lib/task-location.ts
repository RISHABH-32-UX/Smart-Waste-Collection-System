import { api } from "./api";

type LocationResult = { insideGeofence: boolean; entryConfirmed: boolean; taskStatus: string };

function currentPosition(): Promise<GeolocationPosition> {
  return new Promise((resolve, reject) => navigator.geolocation.getCurrentPosition(
    resolve,
    reject,
    { enableHighAccuracy: true, timeout: 15_000, maximumAge: 0 },
  ));
}

/** Records a fresh browser location; the server transitions the task only when it is inside the geofence. */
export async function checkInAtTask(taskId: string): Promise<LocationResult> {
  const position = await currentPosition();
  return api<LocationResult>(`/worker/tasks/${taskId}/location-events`, {
    method: "POST",
    body: JSON.stringify({
      latitude: position.coords.latitude,
      longitude: position.coords.longitude,
      accuracyMeters: position.coords.accuracy,
      capturedAt: new Date(position.timestamp).toISOString(),
    }),
  });
}

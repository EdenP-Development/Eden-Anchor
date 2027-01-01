// Prototype only. Not registered, served or included in the deployed Worker package.
// No subscription, permissions, network requests, caching, storage, or message content.
const TAG = "anchor-circle-update";
const PATH = "/circle/web";

export function validCircleWake(payload) {
  if (typeof payload !== "string" || payload.length > 96) return false;
  try {
    const value = JSON.parse(payload);
    return value !== null && typeof value === "object" && !Array.isArray(value) &&
      Object.keys(value).sort().join(",") === "kind,v" &&
      value.v === 1 && value.kind === "circle_update";
  } catch { return false; }
}

export function circleNotice(payload) {
  if (!validCircleWake(payload)) return null;
  // No sender identity, message, medication, mood, URL or private identifiers.
  return {
    title: "Eden Anchor",
    options: {body: "Open Anchor to check your circle.", tag: TAG}
  };
}

export async function openCircleHome(clients, origin) {
  const home = new URL(PATH, origin).href;
  // Only reuse the exact clean home URL. Do not focus an invitation URL or
  // navigate unrelated tabs. No destination is accepted from the notification.
  const windows = await clients.matchAll({type:"window", includeUncontrolled:true});
  const existing = windows.find(client => client.url === home && typeof client.focus === "function");
  if (existing) {
    try { await existing.focus(); return; } catch { /* open the clean home instead */ }
  }
  await clients.openWindow(home);
}

/** Future explicit service-worker entrypoint can install these handlers. */
export function installCirclePushHandler(scope) {
  scope.addEventListener("push", event => {
    event.waitUntil((async () => {
      let payload;
      try { payload = event.data?.text(); } catch { return; }
      const notice = circleNotice(payload);
      if (notice) await scope.registration.showNotification(notice.title,notice.options);
    })());
  });
  scope.addEventListener("notificationclick", event => {
    if (event.notification?.tag !== TAG) return;
    event.notification.close();
    event.waitUntil(openCircleHome(scope.clients,scope.location.origin));
  });
}

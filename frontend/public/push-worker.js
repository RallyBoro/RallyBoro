// No fetch handler or offline cache. A push is only a signal to check the live schedule.
self.addEventListener("push", (event) => {
  event.waitUntil(
    self.registration.showNotification("RallyBoro", {
      body: "Your volunteer schedule has changed. Tap to review.",
      icon: "/assets/rally-192.png",
      tag: "schedule-change",
    }),
  );
});
self.addEventListener("notificationclick", (event) => {
  event.notification.close();
  const guest = new URL(self.registration.scope).pathname === "/guest";
  const path = guest ? "/guest" : "/my-registrations";
  event.waitUntil(
    (async () => {
      const windows = await self.clients.matchAll({ type: "window" });
      const current = windows.find((client) => new URL(client.url).pathname === path);
      if (current) {
        return current.focus();
      }
      return self.clients.openWindow(path);
    })(),
  );
});

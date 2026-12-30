import React from "react";
import { createRoot } from "react-dom/client";
import { createBrowserRouter, RouterProvider } from "react-router-dom";
import "@fontsource-variable/dm-sans/index.css";
import "@fontsource-variable/fraunces/index.css";
import { App } from "./App";
import "./style.css";

if ("serviceWorker" in navigator) {
  void navigator.serviceWorker.register("/push-worker.js").catch(() => {
    // Signup and calendar links remain available when workers are blocked.
  });
}

const router = createBrowserRouter([{ path: "*", element: <App /> }]);
createRoot(document.getElementById("root")!).render(
  <React.StrictMode>
    <RouterProvider router={router} />
  </React.StrictMode>,
);

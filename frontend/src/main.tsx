import "pretendard/dist/web/variable/pretendardvariable-dynamic-subset.css";
import "./app/globals.css";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { RouterProvider } from "react-router/dom";
import { setUnauthorizedHandler } from "./api/client";
import { router } from "./app/router";
import { leaveSignedInApp } from "./app/session";

setUnauthorizedHandler(leaveSignedInApp);

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <RouterProvider router={router} />
  </StrictMode>,
);

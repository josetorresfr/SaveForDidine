import { QueryCache, QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { BrowserRouter } from "react-router";
import { ApiError } from "./api";
import { App } from "./App";
import "./i18n";
import "./index.css";
import { applyTheme, rememberedTheme } from "./theme";

applyTheme(rememberedTheme());

const queries = new QueryClient({
  defaultOptions: {
    queries: { staleTime: 5000, retry: (count, e) => count < 1 && !(e instanceof ApiError && e.status < 500) },
  },
  queryCache: new QueryCache({
    // the session has ended: back to the sign-in page
    onError: (e) => {
      if (e instanceof ApiError && e.status === 401) queries.setQueryData(["me"], null);
    },
  }),
});

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <QueryClientProvider client={queries}>
      <BrowserRouter>
        <App />
      </BrowserRouter>
    </QueryClientProvider>
  </StrictMode>,
);

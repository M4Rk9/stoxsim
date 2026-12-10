import type { MetadataRoute } from "next";
import articles from "./academy/articles.json";
import { calculators } from "./calculators/models";
import { SITE_URL } from "./seo";

export default function sitemap(): MetadataRoute.Sitemap {
  const paths = ["/", "/paper-trading", "/stock-market-simulator-india", "/learn-stock-trading",
    "/about", "/contact", "/support", "/status", "/privacy", "/cookies", "/terms", "/disclaimer",
    "/delete-account", "/academy", "/calculators",
    ...articles.map(a => "/academy/" + a.slug), ...calculators.map(c => "/calculators/" + c.slug)];
  return paths.map(path => ({url: new URL(path, SITE_URL).href}));
}

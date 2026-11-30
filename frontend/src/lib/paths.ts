/**
 * The one spelling of a page path: lowercase (every route is) and without trailing slashes, so
 * "/Wallets/" → "/wallets" and "//" → "/". The screens compare their path exactly (?id=, ?new=1 and
 * the address-bar mirror all go by it), while the router itself matches any case and slash.
 */
export function canonicalPath(pathname: string): string {
  const lower = pathname.toLowerCase();
  if (lower.length <= 1 || !lower.endsWith("/")) return lower;
  return lower.replace(/\/+$/, "") || "/";
}

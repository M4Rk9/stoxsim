import type { ReactNode } from "react";
import Brand from "./Brand";
import PublicLinks from "./PublicLinks";
import styles from "./LegalDocument.module.css";

export default function PublicResource({ title, summary, children }: {title: string; summary: string; children: ReactNode}) {
  return <div className={styles.shell}>
    <header className={styles.header}><Brand /><nav className={styles.resourceNav} aria-label="Learning resources"><a href="/academy">Academy</a><a href="/calculators">Calculators</a></nav></header>
    <main id="main-content" tabIndex={-1} className={styles.document}>
      <h1>{title}</h1><p className={styles.summary}>{summary}</p>
      <div className={styles.content}>{children}</div>
    </main>
    <footer className={styles.footer}><nav aria-label="Site information"><PublicLinks/><a href="/privacy">Privacy</a><a href="/cookies">Cookies</a><a href="/terms">Terms</a><a href="/disclaimer">Risk disclaimer</a></nav></footer>
  </div>;
}

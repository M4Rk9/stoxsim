"use client";
import { useEffect, useState } from "react";
import { authenticatedRequest } from "../campus/client";
import { localDay, reviewDate, type StrategyPlan } from "../lib/strategy";
import styles from "./ResearchHome.module.css";
import ReviewProgress from "./ReviewProgress";
import growth from "./Growth.module.css";
type Note = { id: string; reason: string; plan?: StrategyPlan; reviewedAt?: string | null };
export default function ResearchHome({ userId }: { userId: string }) {
  const [notes, setNotes] = useState<Note[] | null>(null);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    let active = true; setNotes(null); setFailed(false);
    authenticatedRequest<Note[]>("reflections",{},userId).then(value => { if (active && Array.isArray(value)) setNotes(value); })
      .catch(() => { if (active) setFailed(true); });
    return () => { active = false; };
  }, [userId]);
  const due = notes?.filter(note => !note.reviewedAt && note.plan?.reviewOn && note.plan.reviewOn <= localDay()) ?? [];
  const next = due[0] ?? notes?.find(note => !note.reviewedAt);
  return <section className={styles.workspace} aria-labelledby="research-home-title">
    <div className={styles.lead}><span className="eyebrow">RESEARCH</span><h2 id="research-home-title">Research workspace</h2>
      <p>Find a company, build a strategy and review your decisions.</p>
      <div className={styles.actions}><a className={styles.primary} href="/#stock-search">Research a stock or ETF →</a><a href="/journal">Open your journal</a></div>
      
    </div>
    <aside className={styles.review}><span className="eyebrow">STRATEGY JOURNAL</span><h3>{due.length ? "Your review is due" : "Keep your thinking in progress"}</h3>
      {next ? <><p>{next.reason}</p>{next.plan?.reviewOn && <small>Review {reviewDate(next.plan.reviewOn)}</small>}<a href={`/journal?edit=${encodeURIComponent(next.id)}`}>Revisit this idea →</a></>
      : <><p>{failed ? "Your journal could not be loaded. Open it to try again." : notes === null ? "Loading your research…" : "Save your first thesis and choose a review date. Your private notes will be here when you return."}</p><a href="/journal">Start a strategy →</a></>}
    </aside>
    <nav className={styles.tools} aria-label="Workspace tools"><a href="/finwiz"><strong>Finwiz AI</strong><span>Explain and challenge an idea</span></a><a href="/scenario-lab"><strong>Scenario Lab</strong><span>Explore portfolio what-ifs</span></a><a href="/learn"><strong>Learn</strong><span>Build your understanding</span></a><a href="/competitions"><strong>Competitions</strong><span>Explore shared practice</span></a><a href="/stoxie"><strong>Stoxie</strong><span>Read company news</span></a><a href="/market-discovery"><strong>Market discovery</strong><span>Compare market snapshots</span></a><a href="/academy"><strong>Academy</strong><span>Read a market story</span></a><a href="/calculators"><strong>Calculators</strong><span>Explore risk and returns</span></a></nav>
    <div className={styles.weekly}>{notes && <ReviewProgress notes={notes}/>}<section className={growth.panel} aria-label="Weekly research routine"><h2>Weekly research routine</h2><p>{due.length ? "Start with your due journal reviews, then revisit the evidence." : "Set aside time to read, test and reflect; there is no requirement to place a trade."}</p><nav className={growth.links} aria-label="Weekly review steps"><a href="/journal">Review your thesis</a><a href="/stoxie">Read company news</a><a href="/finwiz?prompt=risk">Challenge your assumptions</a><a href="/academy">Read a lesson</a></nav></section></div>
  </section>;
}

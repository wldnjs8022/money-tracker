import { CheckIcon, CircleNotchIcon, UserCircleDashedIcon, WarningCircleIcon } from "@phosphor-icons/react";
import { useEffect, useState } from "react";
import { useSearchParams } from "react-router";
import {
  clearGuestLeft,
  clearLoginNotice,
  continueAsGuest,
  ensureGuestId,
  forgetGuestId,
  logIn,
  peekLoginNotice,
  readGuestId,
  setFlash,
  signUp,
} from "@/api/auth";
import { ApiError, errorMessage } from "@/api/client";
import type { AuthResponse } from "@/api/types";
import { useDocumentTitle } from "@/app/document-title";
import { Amount, Kbd, LogoMark } from "@/components/common";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Tabs, TabsContent, TabsList, TabsTrigger, tabPillVariants } from "@/components/ui/tabs";
import { REVIEW_CHIP, reviewSentence, type ReviewReason } from "@/lib/review";
import { signalSessionChange } from "@/lib/session-signal";
import { cn } from "@/lib/utils";

type Mode = "login" | "signup";

export function LoginRoute() {
  useDocumentTitle("로그인");
  const [searchParams] = useSearchParams();
  const [mode, setMode] = useState<Mode>(searchParams.get("mode") === "signup" ? "signup" : "login");
  const [name, setName] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState("");
  // The guest button's own line: why starting as a guest failed, or why the app came here instead
  // of resuming the guest (too many requests). That notice is shown once, then cleared.
  const [guestError, setGuestError] = useState(() => peekLoginNotice() ?? "");
  useEffect(() => clearLoginNotice(), []);
  const [pending, setPending] = useState<"form" | "guest" | null>(null);
  // A guest id in this browser: the records it holds come along when signing up or logging in.
  const [hasGuest] = useState(() => readGuestId() !== null);

  /**
   * A full load, so this page isn't left mounted in the signed-in tab and the app starts with no state
   * from an earlier account. `pending` stays on until the page goes, which blocks a second submit.
   * Signing in here also undoes an earlier 게스트 나가기, so an expired cookie resumes quietly again,
   * and tells the other open tabs, which reload onto the new session.
   */
  function enter(result: AuthResponse) {
    clearGuestLeft();
    if (!result.user.guest) forgetGuestId();
    if (result.merged > 0) setFlash(`게스트로 적은 기록 ${result.merged.toLocaleString("ko-KR")}건을 계정으로 옮겼어요`);
    // The new session's cookie is set: other open tabs of the app reload onto it.
    signalSessionChange();
    window.location.replace("/");
  }

  async function submit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) return;
    setPending("form");
    setError("");
    setGuestError("");
    try {
      enter(
        mode === "login"
          ? await logIn({ email, password })
          : await signUp({ email, password, name: name.trim() || "나" }),
      );
    } catch (failure) {
      // The server's own sentence (wrong password, taken email), or that it couldn't be reached.
      setError(errorMessage(failure));
      setPending(null);
    }
  }

  async function startAsGuest() {
    if (pending) return;
    setPending("guest");
    setError("");
    setGuestError("");
    try {
      enter(await continueAsGuest(ensureGuestId()));
    } catch (failure) {
      // Only a request can fail to reach the server; anything else happened in this browser.
      setGuestError(failure instanceof ApiError ? failure.message : "게스트로 시작하지 못했어요. 새로고침하고 다시 해 주세요.");
      setPending(null);
    }
  }

  return (
    <main className="page-grid flex min-h-dvh items-center justify-center p-4 sm:p-8">
      <div className="grid w-full max-w-[440px] overflow-hidden rounded-3xl border border-line bg-card text-card-foreground shadow-window lg:max-w-[1040px] lg:grid-cols-[440px_minmax(0,1fr)]">
        <section className="flex flex-col justify-center px-7 py-9 sm:px-10 sm:py-11">
          <LogoMark className="size-10 rounded-[10px]" />
          <h1 className="mt-5 text-[28px] leading-tight font-extrabold tracking-[-0.04em]">가계부</h1>
          <p className="mt-1.5 text-sm text-ink-2">한 줄로 적으면 분류와 계좌는 알아서 나눠요.</p>

          <Tabs
            value={mode}
            onValueChange={(v) => {
              setMode(v as Mode);
              setError("");
            }}
            className="mt-8 gap-6"
          >
            <TabsList variant="segment" aria-label="로그인 또는 회원가입" className="w-full">
              <TabsTrigger value="login">로그인</TabsTrigger>
              <TabsTrigger value="signup">회원가입</TabsTrigger>
            </TabsList>

            {/* One panel whose value follows the mode, so typed email and password carry over.
                It holds focusable fields, so the panel itself stays out of the tab order. */}
            <TabsContent value={mode} tabIndex={-1}>
              <form onSubmit={submit} className="space-y-4">
                {mode === "signup" && (
                  <div className="space-y-1.5">
                    <Label htmlFor="name">이름</Label>
                    <Input
                      id="name"
                      autoComplete="name"
                      value={name}
                      onChange={(e) => setName(e.target.value)}
                      placeholder="뭐라고 부를까요?"
                    />
                  </div>
                )}
                <div className="space-y-1.5">
                  <Label htmlFor="email">이메일</Label>
                  <Input
                    id="email"
                    type="email"
                    autoComplete="email"
                    required
                    autoFocus
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                  />
                </div>
                <div className="space-y-1.5">
                  <Label htmlFor="password">비밀번호</Label>
                  <Input
                    id="password"
                    type="password"
                    autoComplete={mode === "login" ? "current-password" : "new-password"}
                    required
                    minLength={8}
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    placeholder={mode === "signup" ? "8자 이상" : undefined}
                  />
                </div>
                {error && (
                  <p role="alert" className="flex items-start gap-1.5 text-[13px] font-medium text-destructive">
                    <WarningCircleIcon aria-hidden weight="bold" className="mt-px size-4 shrink-0" />
                    {error}
                  </p>
                )}
                <Button type="submit" size="lg" disabled={pending !== null} className="w-full font-bold">
                  {pending === "form" && <CircleNotchIcon aria-hidden weight="bold" className="animate-spin" />}
                  {mode === "login" ? "로그인" : "가입하고 시작하기"}
                </Button>
                {(hasGuest || mode === "signup") && (
                  <p className="text-center text-xs text-ink-3">
                    {hasGuest
                      ? mode === "login"
                        ? "게스트로 적은 기록은 이 계정으로 합쳐요."
                        : "게스트로 적은 기록을 그대로 가져가요."
                      : "가입하면 기본 계좌와 카테고리를 만들어 둬요."}
                  </p>
                )}
              </form>
            </TabsContent>
          </Tabs>

          <div className="mt-6 border-t border-line-soft pt-6">
            {guestError && (
              <p role="alert" className="mb-3 flex items-start gap-1.5 text-[13px] font-medium text-destructive">
                <WarningCircleIcon aria-hidden weight="bold" className="mt-px size-4 shrink-0" />
                {guestError}
              </p>
            )}
            <Button
              type="button"
              variant="outline"
              size="lg"
              disabled={pending !== null}
              onClick={() => void startAsGuest()}
              className="w-full font-semibold"
            >
              {pending === "guest" ? (
                <CircleNotchIcon aria-hidden weight="bold" className="animate-spin" />
              ) : (
                <UserCircleDashedIcon aria-hidden />
              )}
              {hasGuest ? "게스트로 이어서 쓰기" : "로그인 없이 써 보기"}
            </Button>
            <p className="mt-2 text-center text-xs text-ink-3">
              이 브라우저에서만 이어 쓸 수 있어요. 나중에 가입하면 그대로 옮겨 드려요.
            </p>
          </div>
        </section>

        <InboxPreview />
      </div>
    </main>
  );
}

type PreviewRow = {
  memo: string;
  sub: string;
  amount: number;
  type: "expense" | "income";
  reason?: ReviewReason;
  selected?: boolean;
};

// Demo records in the shape the 기록 page shows them (matching the seeded demo account).
const TODAY_ROWS: PreviewRow[] = [
  { memo: "점심 마라탕", sub: "식비 · 신용카드", amount: 11000, type: "expense", reason: "ai", selected: true },
  { memo: "공차 버블티", sub: "카페·간식 · 신용카드", amount: 4800, type: "expense", reason: "ai" },
  { memo: "지하철", sub: "교통 · 신용카드", amount: 2900, type: "expense" },
];
const YESTERDAY_ROWS: PreviewRow[] = [
  { memo: "다이소 수납함", sub: "생활 · 신용카드", amount: 12000, type: "expense", reason: "new_place" },
  { memo: "용돈", sub: "기타 수입 · 주거래 통장", amount: 50000, type: "income" },
];

/**
 * A still picture of the 기록 page (확인할 것 view), built from the app's own pieces.
 * Decorative: hidden from assistive tech and inert, so none of it takes focus or clicks.
 */
function InboxPreview() {
  return (
    <section aria-hidden inert className="hidden flex-col justify-center gap-5 border-l border-line-soft bg-side p-10 lg:flex">
      <div className="overflow-hidden rounded-xl border border-line bg-card">
        <div className="flex gap-1.5 border-b border-line-soft p-3">
          <span className={tabPillVariants({ active: true })}>
            확인할 것 <Badge variant="signal">3</Badge>
          </span>
          <span className={tabPillVariants({ active: false })}>전체</span>
          <span className={tabPillVariants({ active: false })}>이체</span>
        </div>
        <PreviewDay label="오늘" rows={TODAY_ROWS} />
        <PreviewDay label="어제" rows={YESTERDAY_ROWS} />
      </div>

      <div className="rounded-xl border border-line bg-card p-5">
        <div className="flex items-center gap-2">
          <Badge variant="signal" size="lg">
            확인할 것
          </Badge>
          <span className="truncate text-[13px] text-ink-2">{reviewSentence("ai", "식비")}</span>
        </div>
        <p className="mt-3 text-xl font-bold tracking-[-0.035em]">점심 마라탕</p>
        <Amount value={11000} type="expense" className="mt-0.5 block text-[34px] leading-tight font-extrabold tracking-[-0.05em]" />
        <p className="mt-3 rounded-[9px] bg-muted px-3 py-2.5 font-mono text-[13px] text-ink-2">
          점심 마라탕 11000 공차 버블티 4800 카드
        </p>
        <div className="mt-4 flex items-center gap-2">
          <span className={cn(buttonVariants({ variant: "signal", size: "lg" }))}>
            <CheckIcon weight="bold" />
            확인
            <Kbd>E</Kbd>
          </span>
          <span className={cn(buttonVariants({ variant: "outline", size: "lg" }))}>분류 바꾸기</span>
        </div>
      </div>
    </section>
  );
}

function PreviewDay({ label, rows }: { label: string; rows: PreviewRow[] }) {
  return (
    <div>
      <p className="px-4 pt-2.5 pb-1 text-xs font-bold text-ink-3">{label}</p>
      {rows.map((row) => (
        <div
          key={row.memo}
          className={cn("flex min-h-[56px] items-center gap-2.5 border-t border-muted px-4 py-2", row.selected && "bg-muted")}
        >
          <span
            className={cn(
              "size-2.5 shrink-0 rounded-full",
              row.reason ? "bg-signal ring-3 ring-signal/35" : "bg-dot dark:bg-ink-4/60",
            )}
          />
          <span className="min-w-0 flex-1">
            <span className="flex items-center gap-1.5">
              <span className="truncate text-sm font-semibold">{row.memo}</span>
              {row.reason && <Badge variant="tint">{REVIEW_CHIP[row.reason]}</Badge>}
            </span>
            <span className="block truncate text-xs text-ink-3">{row.sub}</span>
          </span>
          <Amount value={row.amount} type={row.type} className="text-sm" />
        </div>
      ))}
    </div>
  );
}

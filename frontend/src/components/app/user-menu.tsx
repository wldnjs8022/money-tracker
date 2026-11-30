import { DesktopIcon, KeyboardIcon, MoonIcon, SignOutIcon, SunIcon, UserPlusIcon } from "@phosphor-icons/react";
import { useTheme } from "@/lib/theme";
import { useNavigate } from "react-router";
import type { CurrentUser } from "@/api/types";
import { useSignOut } from "@/components/app/use-sign-out";
import { useUI } from "@/components/app/ui-provider";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuRadioGroup,
  DropdownMenuRadioItem,
  DropdownMenuSeparator,
  DropdownMenuShortcut,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";

/**
 * Avatar button at the bottom of the icon rail: account, theme, shortcuts and sign-out.
 * A guest sees that its records live only in this browser, and a way to keep them in an account.
 */
export function UserMenu({ user }: { user: CurrentUser }) {
  const { theme, setTheme } = useTheme();
  const { setHelpOpen } = useUI();
  const navigate = useNavigate();
  const signOut = useSignOut();
  const name = user.guest ? "게스트" : user.name.trim() || "나";
  const initial = Array.from(name)[0] ?? "나";

  return (
    <DropdownMenu>
      <DropdownMenuTrigger
        aria-label={`${name} 계정 메뉴`}
        className="flex size-11 items-center justify-center rounded-[10px] outline-none focus-ring transition-colors duration-150 hover:bg-muted aria-expanded:bg-muted"
      >
        <span
          aria-hidden
          className="flex size-8 items-center justify-center rounded-full border border-line bg-muted text-[13px] font-bold text-foreground"
        >
          {initial}
        </span>
      </DropdownMenuTrigger>
      <DropdownMenuContent side="right" align="end" sideOffset={10} className="w-60">
        <div className="px-2.5 pt-2 pb-2.5">
          <p className="truncate text-sm font-bold">{name}</p>
          <p className="truncate text-xs text-ink-3">{user.guest ? "이 브라우저에서만 이어 쓸 수 있어요" : user.email}</p>
        </div>
        {user.guest && (
          <>
            <DropdownMenuSeparator />
            <DropdownMenuItem onSelect={() => void navigate("/login?mode=signup")} className="items-start">
              <UserPlusIcon aria-hidden className="mt-0.5" />
              <span className="min-w-0">
                <span className="block font-semibold">회원가입</span>
                <span className="block text-xs text-ink-3">다른 기기에서도 지금 기록을 이어서 써요</span>
              </span>
            </DropdownMenuItem>
          </>
        )}
        <DropdownMenuSeparator />
        <DropdownMenuLabel>테마</DropdownMenuLabel>
        <DropdownMenuRadioGroup value={theme} onValueChange={setTheme}>
          <DropdownMenuRadioItem value="light">
            <SunIcon aria-hidden /> 라이트
          </DropdownMenuRadioItem>
          <DropdownMenuRadioItem value="dark">
            <MoonIcon aria-hidden /> 다크
          </DropdownMenuRadioItem>
          <DropdownMenuRadioItem value="system">
            <DesktopIcon aria-hidden /> 시스템 설정
          </DropdownMenuRadioItem>
        </DropdownMenuRadioGroup>
        <DropdownMenuSeparator />
        <DropdownMenuItem onSelect={() => setHelpOpen(true)}>
          <KeyboardIcon aria-hidden /> 단축키
          <DropdownMenuShortcut>?</DropdownMenuShortcut>
        </DropdownMenuItem>
        <DropdownMenuItem onSelect={() => void signOut()}>
          <SignOutIcon aria-hidden /> {user.guest ? "게스트 나가기" : "로그아웃"}
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  );
}

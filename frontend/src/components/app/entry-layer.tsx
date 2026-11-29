import { useQuery } from "@tanstack/react-query";
import { entryContextQuery } from "@/api/queries";
import { CommandPalette } from "@/components/app/command-palette";
import { ShortcutsHelp } from "@/components/app/shortcuts-help";
import { QuickEntryDialog } from "@/components/transactions/quick-entry-dialog";
import { TransactionFormDialog } from "@/components/transactions/transaction-form";

/**
 * Global dialogs. Loads wallets/categories once; every mutation refetches them with the rest. Until
 * they arrive (or if they can't), the dialogs simply aren't there; the shell never waits on them.
 */
export function EntryLayer() {
  const { data: ctx } = useQuery(entryContextQuery);
  if (!ctx) return null;
  return (
    <>
      <QuickEntryDialog ctx={ctx} />
      <TransactionFormDialog ctx={ctx} />
      <CommandPalette ctx={ctx} />
      <ShortcutsHelp />
    </>
  );
}

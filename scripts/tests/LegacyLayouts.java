/**
 * The three pet panels as they were BEFORE the redesign, rebuilt from the old render() code, so the
 * tests and the web page can say exactly how much glass was removed — a number from code, not from memory.
 *
 * Same legend as PetGuiLayout, plus the old glass:
 *   l  lime pane      y  gray pane      q  light-gray "empty slot" placeholder pane
 *
 * The state is the typical one: nothing worn, one page, and a full page of pets / candidates (the
 * kindest case for the old design — fewer pets would leave more glass showing).
 */
final class LegacyLayouts {

    private LegacyLayouts() {
    }

    private static char pane(int slot) {
        return slot % 2 == 0 ? 'l' : 'y'; // the old frame alternated lime / gray by slot parity
    }

    private static String[] rows(char[] cells) {
        String[] out = new String[cells.length / 9];
        for (int row = 0; row < out.length; row++) {
            out[row] = new String(cells, row * 9, 9);
        }
        return out;
    }

    /** 27 slots: every slot framed, then information, four previews, the button and statistics on top. */
    static String[] crate() {
        char[] cells = new char[27];
        for (int slot = 0; slot < cells.length; slot++) {
            cells[slot] = pane(slot);
        }
        cells[4] = 'i';
        for (int slot : new int[] {10, 11, 15, 16}) {
            cells[slot] = 'p';
        }
        cells[13] = 'b';
        cells[22] = 't';
        return rows(cells);
    }

    /** 54 slots: the top and bottom rows framed; worn slots were glass placeholders; 36 pets a page. */
    static String[] inventory() {
        char[] cells = new char[54];
        for (int slot = 0; slot < cells.length; slot++) {
            cells[slot] = slot < 9 || slot >= 45 ? pane(slot) : 'L';
        }
        for (int slot : new int[] {1, 2, 3}) {
            cells[slot] = 'q';
        }
        cells[4] = 'i';
        cells[6] = 'm';
        cells[49] = 'g';
        return rows(cells);
    }

    /** 54 slots: framed top, bottom and both sides; five glass input placeholders and a glass preview. */
    static String[] machine() {
        char[] cells = new char[54];
        for (int slot = 0; slot < cells.length; slot++) {
            boolean frame = slot < 9 || slot >= 45 || slot % 9 == 0 || slot % 9 == 8;
            cells[slot] = frame ? pane(slot) : '.';
        }
        for (int slot = 27; slot <= 44; slot++) {
            cells[slot] = 'L'; // the candidate list overwrote the frame where it reached
        }
        cells[4] = 'i';
        cells[49] = '<';
        for (int slot = 11; slot <= 15; slot++) {
            cells[slot] = 'q';
        }
        cells[20] = 'q';
        cells[22] = 'f';
        cells[24] = 'x';
        return rows(cells);
    }

    /** How many cells of a plan are glass, old or new. */
    static int glass(String[] rows) {
        int total = 0;
        for (String row : rows) {
            for (char c : row.toCharArray()) {
                if ("lyq#s".indexOf(c) >= 0) {
                    total++;
                }
            }
        }
        return total;
    }
}

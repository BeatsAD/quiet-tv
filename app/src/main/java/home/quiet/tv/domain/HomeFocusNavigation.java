package home.quiet.tv.domain;

/**
 * Pure Java directional focus navigation engine for the TV home screen
 * (top action bar, dock row, and multi-row app grid).
 */
public final class HomeFocusNavigation {
    public enum Direction {
        LEFT, RIGHT, UP, DOWN
    }

    public static final class Layout {
        public final int pillCount;
        public final int dockCount;
        public final int appsCount;
        public final int appColumns;
        public final boolean homeAppsVisible;
        public final boolean rightButtonsVisible;

        public Layout(int pillCount, int dockCount, int appsCount, int appColumns,
                      boolean homeAppsVisible, boolean rightButtonsVisible) {
            this.pillCount = Math.max(0, pillCount);
            this.dockCount = Math.max(0, dockCount);
            this.appsCount = Math.max(0, appsCount);
            this.appColumns = Math.max(0, appColumns);
            this.homeAppsVisible = homeAppsVisible;
            this.rightButtonsVisible = rightButtonsVisible && pillCount > 0;
        }
    }

    public static final class Cursor {
        public final int row;
        public final int topColumn;
        public final int column;
        public final int restoreColumn;

        public Cursor(int row, int topColumn, int column, int restoreColumn) {
            this.row = row;
            this.topColumn = topColumn;
            this.column = column;
            this.restoreColumn = restoreColumn;
        }
    }

    public static final class Step {
        public final int row;
        public final int topColumn;
        public final int column;
        public final int restoreColumn;
        public final boolean changed;
        public final boolean selectFirstApp;

        Step(int row, int topColumn, int column, int restoreColumn, boolean changed, boolean selectFirstApp) {
            this.row = row;
            this.topColumn = topColumn;
            this.column = column;
            this.restoreColumn = restoreColumn;
            this.changed = changed;
            this.selectFirstApp = selectFirstApp;
        }
    }

    private HomeFocusNavigation() {}

    public static int gridRows(int appsCount, int appColumns) {
        if (appsCount <= 0 || appColumns <= 0) return 0;
        return 1 + (appsCount - 1) / appColumns;
    }

    public static int maxColumn(int row, Layout layout) {
        if (row < 0) return layout.pillCount - 1;
        if (row == 0) return layout.homeAppsVisible ? Math.max(0, layout.dockCount - 1) : 0;
        return Math.min(layout.appColumns - 1, layout.appsCount - (row - 1) * layout.appColumns - 1);
    }

    public static Step move(Cursor current, Direction direction, Layout layout) {
        int row = current.row;
        int topColumn = current.topColumn;
        int column = current.column;
        int restoreColumn = current.restoreColumn;
        boolean selectFirstApp = false;
        int rows = gridRows(layout.appsCount, layout.appColumns);

        if (row < 0) {
            if (direction == Direction.LEFT) {
                topColumn = Math.max(0, topColumn - 1);
            } else if (direction == Direction.RIGHT) {
                topColumn = Math.min(layout.pillCount - 1, topColumn + 1);
            } else if (direction == Direction.DOWN) {
                if (layout.homeAppsVisible && layout.dockCount > 0) {
                    row = 0;
                    column = Math.min(restoreColumn, maxColumn(0, layout));
                } else if (rows > 0) {
                    row = 1;
                    column = 0;
                    selectFirstApp = true;
                }
            }
        } else {
            if (direction == Direction.LEFT) {
                column = row == 0 && column == 0 ? maxColumn(row, layout) : Math.max(0, column - 1);
            } else if (direction == Direction.RIGHT) {
                column = row == 0 && column == maxColumn(row, layout) ? 0 : Math.min(maxColumn(row, layout), column + 1);
            } else if (direction == Direction.UP) {
                if (row == 1) {
                    row = 0;
                    column = 0;
                    selectFirstApp = true;
                } else if (row > 1) {
                    row--;
                    column = Math.min(column, maxColumn(row, layout));
                } else if (layout.rightButtonsVisible) {
                    restoreColumn = column;
                    row = -1;
                }
            } else if (direction == Direction.DOWN && row < rows) {
                if (row == 0) {
                    restoreColumn = column;
                    row = 1;
                    column = 0;
                    selectFirstApp = true;
                } else {
                    row++;
                    column = Math.min(column, maxColumn(row, layout));
                }
            }
        }

        boolean changed = current.row != row || current.topColumn != topColumn || current.column != column;
        return new Step(row, topColumn, column, restoreColumn, changed, selectFirstApp);
    }
}

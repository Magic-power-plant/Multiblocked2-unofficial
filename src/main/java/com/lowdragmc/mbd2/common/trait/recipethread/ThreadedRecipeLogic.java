package com.lowdragmc.mbd2.common.trait.recipethread;

import com.lowdragmc.lowdraglib.syncdata.annotation.DropSaved;
import com.lowdragmc.lowdraglib.syncdata.annotation.Persisted;
import com.lowdragmc.lowdraglib.syncdata.field.ManagedFieldHolder;
import com.lowdragmc.mbd2.api.machine.IMachine;
import com.lowdragmc.mbd2.api.recipe.MBDRecipe;
import com.lowdragmc.mbd2.api.recipe.RecipeLogic;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Additional logical recipe lane owned by {@link RecipeThreadTrait}.
 *
 * <p>Each instance reuses the standard {@link RecipeLogic} state machine but filters recipe candidates through
 * per-thread whitelist/blacklist settings and assignment sets supplied by the owning trait. It is persisted as trait
 * state and is expected to tick on the logical server thread, not on a Java background thread.</p>
 */
public class ThreadedRecipeLogic extends RecipeLogic {
    public static final ManagedFieldHolder MANAGED_FIELD_HOLDER =
            new ManagedFieldHolder(ThreadedRecipeLogic.class, RecipeLogic.MANAGED_FIELD_HOLDER);

    @Override
    public ManagedFieldHolder getFieldHolder() {
        return MANAGED_FIELD_HOLDER;
    }

    private final int threadId;

    @DropSaved
    @Persisted
    private final Set<String> whitelist = new HashSet<>();

    @DropSaved
    @Persisted
    private final Set<String> blacklist = new HashSet<>();

    private volatile Set<String> externalRecipeBlocklist = Set.of();
    private volatile Set<String> externalRecipeAllowlist = Set.of();
    private volatile Set<ResourceLocation> externalRecipeAllowlistIds = Set.of();
    private volatile boolean externalRecipeAllowlistEnabled;
    private volatile boolean unassignedSearchSuppressed;
    private volatile boolean forceExhaustiveSearch;
    private volatile SearchCoverage lastSearchCoverage = SearchCoverage.EXHAUSTIVE;

    @DropSaved
    @Persisted
    private String idleText;

    @DropSaved
    @Persisted
    private String runningText;

    @DropSaved
    @Persisted
    private String waitingText;

    /**
     * Creates a logical recipe lane for one machine.
     *
     * @param machine  machine whose recipes will be executed by this lane
     * @param threadId logical lane id; extra lanes start at {@code 1}
     */
    public ThreadedRecipeLogic(IMachine machine, int threadId) {
        super(machine);
        this.threadId = threadId;
    }

    /**
     * Returns this lane's stable logical id.
     *
     * @return lane id, where {@code 1..n} are extra lanes managed by {@link RecipeThreadTrait}
     */
    public int getThreadId() {
        return threadId;
    }

    /**
     * Returns the mutable persisted whitelist backing this lane.
     *
     * <p>Entries are lower-case recipe id strings. Callers that mutate the set should do so from the server thread
     * and understand that it directly affects subsequent recipe searches.</p>
     *
     * @return mutable whitelist set
     */
    public Set<String> getWhitelist() {
        return whitelist;
    }

    /**
     * Returns the mutable persisted blacklist backing this lane.
     *
     * @return mutable set of lower-case recipe id strings excluded from this lane
     */
    public Set<String> getBlacklist() {
        return blacklist;
    }

    void replaceConfiguredRecipeFilters(RecipeThreadFilter filter) {
        whitelist.clear();
        whitelist.addAll(filter.whitelist());
        blacklist.clear();
        blacklist.addAll(filter.blacklist());
    }

    /**
     * Replaces the transient blocklist supplied by the coordinator.
     *
     * <p>This is used to prevent two lanes from starting the same recipe when same-recipe execution is disabled.
     * Passing {@code null} clears the blocklist.</p>
     *
     * @param recipeIdsLowercase lower-case recipe ids to reject during search
     */
    public void setExternalRecipeBlocklist(Set<String> recipeIdsLowercase) {
        externalRecipeBlocklist = recipeIdsLowercase == null || recipeIdsLowercase.isEmpty()
                ? Set.of()
                : Set.copyOf(recipeIdsLowercase);
    }

    /**
     * Restricts this lane to a transient set of assigned recipe ids.
     *
     * <p>An empty or {@code null} set disables the external allowlist entirely. Entries must already be lower-case
     * recipe id strings.</p>
     *
     * @param recipeIdsLowercase recipe ids this lane may search
     */
    public void setExternalRecipeAllowlist(Set<String> recipeIdsLowercase) {
        if (recipeIdsLowercase == null || recipeIdsLowercase.isEmpty()) {
            disableExternalRecipeAllowlist();
            return;
        }
        externalRecipeAllowlistEnabled = true;
        unassignedSearchSuppressed = false;
        externalRecipeAllowlist = Set.copyOf(recipeIdsLowercase);
        externalRecipeAllowlistIds = parseRecipeIds(recipeIdsLowercase);
    }

    /**
     * Clears the transient assignment allowlist.
     */
    public void disableExternalRecipeAllowlist() {
        externalRecipeAllowlistEnabled = false;
        unassignedSearchSuppressed = false;
        externalRecipeAllowlist = Set.of();
        externalRecipeAllowlistIds = Set.of();
    }

    void setAssignedRecipeId(String recipeIdLowercase) {
        setAssignedRecipeId(recipeIdLowercase, true);
    }

    void setAssignedRecipeId(String recipeIdLowercase, boolean discoverWhenUnassigned) {
        if (recipeIdLowercase == null || recipeIdLowercase.isEmpty()) {
            externalRecipeAllowlistEnabled = false;
            unassignedSearchSuppressed = !discoverWhenUnassigned;
            externalRecipeAllowlist = Set.of();
            externalRecipeAllowlistIds = Set.of();
            return;
        }
        externalRecipeAllowlistEnabled = true;
        unassignedSearchSuppressed = false;
        externalRecipeAllowlist = Set.of(recipeIdLowercase);
        ResourceLocation recipeId = ResourceLocation.tryParse(recipeIdLowercase);
        externalRecipeAllowlistIds = recipeId == null ? Set.of() : Set.of(recipeId);
    }

    /**
     * Returns this lane's custom idle text key.
     *
     * @return trimmed localization key or literal text, or {@code null} to use the trait default
     */
    public String getIdleText() {
        return idleText;
    }

    /**
     * Stores custom idle text for this lane.
     *
     * @param idleText localization key or literal text; blank values are normalized to {@code null}
     */
    public void setIdleText(String idleText) {
        this.idleText = normalizeText(idleText);
    }

    /**
     * Returns this lane's custom running text key.
     *
     * @return trimmed localization key or literal text, or {@code null} to use the trait default
     */
    public String getRunningText() {
        return runningText;
    }

    /**
     * Stores custom running text for this lane.
     *
     * @param runningText localization key or literal text; blank values are normalized to {@code null}
     */
    public void setRunningText(String runningText) {
        this.runningText = normalizeText(runningText);
    }

    /**
     * Returns this lane's custom waiting text key.
     *
     * @return trimmed localization key or literal text, or {@code null} to use the trait default
     */
    public String getWaitingText() {
        return waitingText;
    }

    /**
     * Stores custom waiting text for this lane.
     *
     * @param waitingText localization key or literal text; blank values are normalized to {@code null}
     */
    public void setWaitingText(String waitingText) {
        this.waitingText = normalizeText(waitingText);
    }

    /**
     * Adds one recipe id to the persisted whitelist.
     *
     * @param recipeId lower-case recipe id string
     */
    public void addToWhitelist(String recipeId) {
        whitelist.add(recipeId);
    }

    /**
     * Removes one recipe id from the persisted whitelist.
     *
     * @param recipeId lower-case recipe id string
     */
    public void removeFromWhitelist(String recipeId) {
        whitelist.remove(recipeId);
    }

    /**
     * Clears every persisted whitelist entry.
     */
    public void clearWhitelist() {
        whitelist.clear();
    }

    /**
     * Searches the assigned recipe first and falls back to one exhaustive discovery search when the assignment no
     * longer matches machine contents.
     *
     * <p>The assigned-id predicate runs before capability simulation, so a stable lane matches at most its assigned
     * recipe instead of every recipe in the machine's recipe types. Immutable allowlist snapshots keep this path safe
     * when the base logic performs searching asynchronously.</p>
     *
     * @return raw matches for the assigned recipe, or exhaustive matches during discovery
     */
    @Override
    protected List<MBDRecipe> searchRecipe() {
        if (!externalRecipeAllowlistEnabled && unassignedSearchSuppressed) {
            lastSearchCoverage = SearchCoverage.SKIPPED;
            return List.of();
        }
        Set<ResourceLocation> assignmentSnapshot = externalRecipeAllowlistIds;
        boolean recoveringAssignment = forceExhaustiveSearch;
        boolean restrictToAssignment = externalRecipeAllowlistEnabled
                && !assignmentSnapshot.isEmpty()
                && !recoveringAssignment;
        forceExhaustiveSearch = false;

        if (restrictToAssignment) {
            List<MBDRecipe> assignedMatches = searchRecipesById(assignmentSnapshot);
            if (!assignedMatches.isEmpty()) {
                lastSearchCoverage = SearchCoverage.ASSIGNED;
                return assignedMatches;
            }
            recoveringAssignment = true;
        }

        lastSearchCoverage = recoveringAssignment
                ? SearchCoverage.RECOVERY_EXHAUSTIVE
                : SearchCoverage.EXHAUSTIVE;
        return super.searchRecipe();
    }

    @Override
    protected boolean wasLastRecipeSearchExhaustive() {
        return lastSearchCoverage == SearchCoverage.EXHAUSTIVE
                || lastSearchCoverage == SearchCoverage.RECOVERY_EXHAUSTIVE;
    }

    /**
     * Applies the latest lane filters after the coordinator has consumed exhaustive search results and refreshed
     * assignments on the logical server thread.
     */
    @Override
    protected List<MBDRecipe> filterSearchedRecipes(List<MBDRecipe> allRecipes) {
        Set<String> assignmentSnapshot = externalRecipeAllowlist;
        Set<String> blocklistSnapshot = externalRecipeBlocklist;
        boolean assignmentEnabled = externalRecipeAllowlistEnabled && !isRecoveringAssignment();

        List<MBDRecipe> candidates = new ArrayList<>(allRecipes.size());

        for (MBDRecipe recipe : allRecipes) {
            String recipeId = recipeId(recipe);
            if (assignmentEnabled && !assignmentSnapshot.contains(recipeId)) {
                continue;
            }
            if (!blacklist.isEmpty() && blacklist.contains(recipeId)) {
                continue;
            }
            if (!blocklistSnapshot.isEmpty() && blocklistSnapshot.contains(recipeId)) {
                continue;
            }
            if (!whitelist.isEmpty() && !whitelist.contains(recipeId)) {
                continue;
            }
            candidates.add(recipe);
        }

        return candidates;
    }

    @Override
    protected void onRecipeSearchHandled(boolean recipeStarted) {
        SearchCoverage handledCoverage = lastSearchCoverage;
        if (handledCoverage == SearchCoverage.ASSIGNED && !recipeStarted) {
            forceExhaustiveSearch = true;
        } else if (handledCoverage == SearchCoverage.RECOVERY_EXHAUSTIVE && recipeStarted) {
            RecipeThreadTrait trait = RecipeThreadTrait.get(machine);
            if (trait != null) {
                trait.markRecipeAssignmentDirty();
            }
        }
        if (handledCoverage == SearchCoverage.RECOVERY_EXHAUSTIVE) {
            lastSearchCoverage = SearchCoverage.SKIPPED;
        }
    }

    boolean isRecoveringAssignment() {
        return lastSearchCoverage == SearchCoverage.RECOVERY_EXHAUSTIVE;
    }

    private static String recipeId(MBDRecipe recipe) {
        return recipe == null || recipe.getId() == null
                ? ""
                : recipe.getId().toString().toLowerCase(Locale.ROOT);
    }

    private static Set<ResourceLocation> parseRecipeIds(Set<String> recipeIdsLowercase) {
        if (recipeIdsLowercase == null || recipeIdsLowercase.isEmpty()) return Set.of();
        Set<ResourceLocation> recipeIds = new HashSet<>(recipeIdsLowercase.size());
        for (String recipeId : recipeIdsLowercase) {
            ResourceLocation parsed = ResourceLocation.tryParse(recipeId);
            if (parsed != null) {
                recipeIds.add(parsed);
            }
        }
        return recipeIds.isEmpty() ? Set.of() : Set.copyOf(recipeIds);
    }

    private enum SearchCoverage {
        SKIPPED,
        ASSIGNED,
        EXHAUSTIVE,
        RECOVERY_EXHAUSTIVE
    }

    /**
     * Marks the cached last recipe as dirty before delegating finish handling.
     */
    @Override
    public void onRecipeFinish() {
        markLastRecipeDirty();
        super.onRecipeFinish();
    }

    /**
     * Chooses the display text for the lane's current state.
     *
     * @param defaultIdle    fallback when idle text is unset
     * @param defaultRunning fallback when running text is unset
     * @param defaultWaiting fallback when waiting text is unset
     * @return lane-specific text if configured, otherwise the relevant fallback
     */
    public String getStatusText(String defaultIdle, String defaultRunning, String defaultWaiting) {
        if (isIdle()) {
            return idleText != null && !idleText.isEmpty() ? idleText : defaultIdle;
        } else if (isWorking()) {
            return runningText != null && !runningText.isEmpty() ? runningText : defaultRunning;
        } else if (isWaiting()) {
            return waitingText != null && !waitingText.isEmpty() ? waitingText : defaultWaiting;
        }
        return defaultIdle;
    }

    private static String normalizeText(String text) {
        if (text == null) return null;
        String trimmed = text.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}

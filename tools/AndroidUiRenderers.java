import com.sun.source.tree.*;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import javax.tools.ToolProvider;

class AndroidUiRenderers {
    private final Map<String, List<Tree>> methods = new HashMap<>();
    private final Map<String, String> storage = new LinkedHashMap<>();
    private final Map<String, String> sections = new HashMap<>();
    private final Set<String> rendered = new HashSet<>();
    private List<String> prayers = List.of();
    private int tvPrayerRows;

    public static void main(String[] args) throws IOException {
        AndroidUiRenderers check = new AndroidUiRenderers();
        for (int i = 2; i < args.length; i++) {
            String[] entry = args[i].split("\\|", -1);
            check.storage.put(entry[0], entry[1]);
            check.sections.put(entry[0], entry[2]);
        }
        boolean tv = args[0].equals("tv");
        check.read(Path.of(args[1]), tv ? List.of("SettingsActivity", "AboutActivity", "AllAppsActivity", "PrayerDayActivity", "PairingActivity", "MainActivity") :
                List.of("PhoneUi", "PhoneSettingsFiles", "PhoneStore", "PhoneAppearance", "PhoneCalendar", "PhoneRadioUi", "PhoneTestUi", "PhoneLocationUi", "MainActivity"));
        if (tv) check.tv(); else check.phone();
        Set<String> missing = new TreeSet<>(check.storage.keySet());
        missing.removeAll(check.rendered);
        if (!missing.isEmpty()) throw new IllegalStateException("Missing Android " + args[0] + " renderer: " + String.join(", ", missing));
        System.out.println("Verified Android " + args[0] + " renderer sites for " + check.storage.size() + " supported shared controls");
    }

    private void read(Path root, List<String> classes) throws IOException {
        var compiler = ToolProvider.getSystemJavaCompiler();
        try (var files = compiler.getStandardFileManager(null, Locale.ROOT, StandardCharsets.UTF_8)) {
            var sources = files.getJavaFileObjectsFromPaths(classes.stream().map(name -> root.resolve(name + ".java")).toList());
            JavacTask task = (JavacTask) compiler.getTask(null, files, null, List.of("-proc:none"), null, sources);
            for (var unit : task.parse()) for (var declaration : unit.getTypeDecls()) {
                if (!(declaration instanceof ClassTree type)) continue;
                for (var member : type.getMembers()) {
                    if (member instanceof MethodTree method && method.getBody() != null)
                        methods.computeIfAbsent(type.getSimpleName() + "." + method.getName(), unused -> new ArrayList<>()).add(method.getBody());
                    if (type.getSimpleName().contentEquals("PhoneStore") && member instanceof VariableTree field && field.getName().contentEquals("PRAYERS"))
                        prayers = strings(field.getInitializer());
                    if (type.getSimpleName().contentEquals("PrayerDayActivity") && member instanceof VariableTree field
                            && field.getName().contentEquals("ROWS") && field.getInitializer() instanceof LiteralTree literal
                            && literal.getValue() instanceof Integer count)
                        tvPrayerRows = count;
                }
            }
        }
    }

    private static class Nodes extends TreeScanner<Void, Void> {
        final List<MethodInvocationTree> calls = new ArrayList<>();
        final List<EnhancedForLoopTree> loops = new ArrayList<>();
        final List<ForLoopTree> indexed = new ArrayList<>();
        final List<CaseTree> cases = new ArrayList<>();
        final List<IfTree> conditions = new ArrayList<>();
        final List<ExpressionTree> returns = new ArrayList<>();
        @Override public Void visitReturn(ReturnTree statement, Void unused) {
            returns.add(statement.getExpression());
            return super.visitReturn(statement, unused);
        }
        @Override public Void visitClass(ClassTree nested, Void unused) { return null; }
        @Override public Void visitIf(IfTree branch, Void unused) {
            conditions.add(branch);
            ExpressionTree condition = branch.getCondition();
            while (condition instanceof ParenthesizedTree group) condition = group.getExpression();
            if (condition instanceof LiteralTree literal && literal.getValue() instanceof Boolean truth)
                return scan(truth ? branch.getThenStatement() : branch.getElseStatement(), unused);
            return super.visitIf(branch, unused);
        }
        final List<NewClassTree> constructors = new ArrayList<>();
        @Override public Void visitNewClass(NewClassTree type, Void unused) {
            constructors.add(type);
            return super.visitNewClass(type, unused);
        }
        final Map<String, ExpressionTree> variables = new HashMap<>();
        @Override public Void visitLambdaExpression(LambdaExpressionTree lambda, Void unused) { return null; }
        @Override public Void visitMethodInvocation(MethodInvocationTree call, Void unused) {
            calls.add(call);
            return super.visitMethodInvocation(call, unused);
        }
        @Override public Void visitVariable(VariableTree variable, Void unused) {
            variables.put(variable.getName().toString(), variable.getInitializer());
            return super.visitVariable(variable, unused);
        }
        @Override public Void visitAssignment(AssignmentTree assignment, Void unused) {
            variables.put(assignment.getVariable().toString(), assignment.getExpression());
            return super.visitAssignment(assignment, unused);
        }
        @Override public Void visitEnhancedForLoop(EnhancedForLoopTree loop, Void unused) {
            loops.add(loop);
            return super.visitEnhancedForLoop(loop, unused);
        }
        @Override public Void visitForLoop(ForLoopTree loop, Void unused) {
            indexed.add(loop);
            return super.visitForLoop(loop, unused);
        }
        @Override public Void visitCase(CaseTree branch, Void unused) {
            cases.add(branch);
            return super.visitCase(branch, unused);
        }
        List<MethodInvocationTree> calls(String name) {
            return calls.stream().filter(call -> call.getMethodSelect().toString().equals(name)).toList();
        }
        boolean has(String name) { return !calls(name).isEmpty(); }
        boolean uses(String name, String firstArgument) {
            return calls(name).stream().anyMatch(call -> !call.getArguments().isEmpty()
                    && call.getArguments().get(0).toString().equals(firstArgument));
        }
    }

    private Nodes method(String name) {
        Nodes nodes = new Nodes();
        nodes.scan(methods.getOrDefault(name, List.of()), null);
        return nodes;
    }

    private static Nodes nodes(Tree tree) {
        Nodes nodes = new Nodes();
        nodes.scan(tree, null);
        return nodes;
    }

    private static String string(Tree tree) {
        return tree instanceof LiteralTree literal && literal.getValue() instanceof String s ? s : "";
    }

    private static List<String> strings(Tree tree) {
        if (!(tree instanceof NewArrayTree array) || array.getInitializers() == null) return List.of();
        return array.getInitializers().stream().map(AndroidUiRenderers::string).toList();
    }

    private static boolean completePrayerLoop(ForLoopTree loop, String bound) {
        return loop.getInitializer().size() == 1 && loop.getInitializer().get(0) instanceof VariableTree index
                && index.getName().contentEquals("i") && index.getInitializer() instanceof LiteralTree initial
                && Integer.valueOf(0).equals(initial.getValue()) && loop.getCondition() != null
                && loop.getCondition().toString().equals("i < " + bound)
                && loop.getUpdate().size() == 1 && loop.getUpdate().get(0).getExpression().toString().equals("i++");
    }

    private void tv() {
        var rows = method("SettingsActivity.rowsFor");
        var build = method("SettingsActivity.buildRows");
        boolean tiles = build.has("addRow") && method("SettingsActivity.addRow").uses("rowList.addView", "r.tile");
        if (build.has("rowsFor") && tiles) {
            collectRows(rows);
            if (rows.has("homeRows")) collectRows(method("SettingsActivity.homeRows"));
            if (method("SettingsActivity.voiceRow").constructors.stream().anyMatch(row -> row.getIdentifier().toString().equals("Row")
                    && row.getArguments().get(0).toString().equals("id")))
                for (var item : rowItems(rows))
                    if (item instanceof MethodInvocationTree voice && voice.getMethodSelect().toString().equals("voiceRow"))
                        rendered.add(string(voice.getArguments().get(0)));
        }
        if (tiles && build.calls("rows.addAll").stream().anyMatch(call ->
                call.getArguments().get(0) instanceof SwitchExpressionTree pages
                    && pages.getCases().stream().anyMatch(page -> page.getExpressions().stream().anyMatch(key -> string(key).equals("adhan-screen"))
                        && page.getBody() instanceof MethodInvocationTree rowsCall && rowsCall.getMethodSelect().toString().equals("adhanScreenRows")))) {
            collectRows(method("SettingsActivity.adhanScreenRows"));
        }
        if (tiles && build.calls("rows.addAll").stream().anyMatch(call ->
                call.getArguments().get(0) instanceof SwitchExpressionTree pages
                    && pages.getCases().stream().anyMatch(page -> page.getExpressions().stream().anyMatch(key -> string(key).equals("tests"))
                        && page.getBody() instanceof MethodInvocationTree rowsCall && rowsCall.getMethodSelect().toString().equals("testRows")))) {
            var tests = method("SettingsActivity.testRows");
            collectRows(tests);
            if (method("SettingsActivity.testAction").returns.stream().anyMatch(value -> value instanceof NewClassTree row
                    && row.getIdentifier().toString().equals("Row") && row.getArguments().get(0).toString().equals("id")))
                for (var item : rowItems(tests))
                    if (item instanceof MethodInvocationTree action && action.getMethodSelect().toString().equals("testAction"))
                        rendered.add(string(action.getArguments().get(0)));
        }
        if (build.has("offsetRows") && tiles) {
            var offsets = method("SettingsActivity.offsetRows");
            for (var item : offsets.calls("result.add")) {
                if (item.getArguments().get(0) instanceof NewClassTree row && row.getIdentifier().toString().equals("Row"))
                    rendered.add(string(row.getArguments().get(0)));
            }
            for (var loop : offsets.indexed) {
                if (!completePrayerLoop(loop, "t.prayerNames().length") || !(loop.getStatement() instanceof BlockTree block)
                        || block.getStatements().size() != 2 || !(block.getStatements().get(0) instanceof VariableTree prayer)
                        || !prayer.getName().contentEquals("prayer") || !prayer.getInitializer().toString().equals("i")
                        || !(block.getStatements().get(1) instanceof ExpressionStatementTree statement)
                        || !(statement.getExpression() instanceof MethodInvocationTree call)
                        || !call.getMethodSelect().toString().equals("result.add")) continue;
                if (call.getArguments().get(0) instanceof NewClassTree row && row.getIdentifier().toString().equals("Row")
                        && row.getArguments().get(0) instanceof BinaryTree id && string(id.getLeftOperand()).equals("offsets.")
                        && id.getRightOperand() instanceof ArrayAccessTree access && access.getIndex().toString().equals("prayer"))
                    strings(access.getExpression()).forEach(name -> rendered.add("offsets." + name));
            }
        }
        if (method("MainActivity.showRadioCard").uses("buttons.addView", "cardPlay"))
            for (var call : method("MainActivity.styleRadio").calls("TvControls.INSTANCE.binding"))
                if (call.getArguments().get(0) instanceof ConditionalExpressionTree action) {
                    rendered.add(string(action.getTrueExpression()));
                    rendered.add(string(action.getFalseExpression()));
                }
        var menu = method("AllAppsActivity.openMenu");
        if (menu.uses("choices.addView", "item")) for (var call : menu.calls("menuActions.add"))
            if (call.getArguments().get(0) instanceof NewClassTree item && item.getIdentifier().toString().equals("MenuAction"))
                rendered.add(string(item.getArguments().get(0)));
        if (method("AboutActivity.addAction").uses("row.addView", "tile")) for (var call : method("AboutActivity.build").calls("addAction"))
            if (call.getArguments().get(1) instanceof MethodInvocationTree action && action.getMethodSelect().toString().equals("action"))
                rendered.add(string(call.getArguments().get(2)));
        var automatic = method("AboutActivity.addAutoUpdates");
        if (method("AboutActivity.build").uses("addAutoUpdates", "footer") && automatic.uses("footer.addView", "automatic")
                && automatic.has("automatic.setTag") && automatic.has("automatic.setOnClickListener")
                && automatic.uses("TvControls.INSTANCE.binding", "AUTO_UPDATES")) rendered.add("about.auto-updates");
        if (method("PairingActivity.action").uses("parent.addView", "tile"))
            for (var call : method("PairingActivity.build").calls("action")) rendered.add(string(call.getArguments().get(1)));
        var bells = method("PrayerDayActivity.prayerRow");
        boolean allRows = tvPrayerRows == 6 && method("PrayerDayActivity.build").indexed.stream()
                .anyMatch(loop -> completePrayerLoop(loop, "ROWS") && loop.getStatement().toString().equals("row[i] = prayerRow(i);"));
        boolean boundBells = bells.conditions.stream().anyMatch(branch -> branch.getCondition().toString().equals("(prayer)")
                && nodes(branch.getThenStatement()).uses("UiContract.INSTANCE.prayerAdhanId", "i")
                && nodes(branch.getThenStatement()).has("b.setTag"));
        if (allRows && boundBells && "PrayerRules.INSTANCE.isPrayer(i)".equals(String.valueOf(bells.variables.get("prayer")))
                && bells.has("b.setOnClickListener") && bells.uses("r.addView", "bell[i]"))
            for (String prayer : List.of("fajr", "dhuhr", "asr", "maghrib", "isha")) rendered.add("prayer.adhan-" + prayer);
    }

    private static List<ExpressionTree> rowItems(Nodes scope) {
        List<ExpressionTree> items = new ArrayList<>();
        List<ExpressionTree> lists = new ArrayList<>(scope.returns);
        for (var add : scope.calls("appearance.addAll")) lists.addAll(add.getArguments());
        for (var list : lists) if (list instanceof MethodInvocationTree call && call.getMethodSelect().toString().equals("Arrays.asList"))
            items.addAll(call.getArguments());
        for (var add : scope.calls("appearance.add")) items.addAll(add.getArguments());
        return items;
    }

    private void collectRows(Nodes scope) {
        for (var item : rowItems(scope)) if (item instanceof NewClassTree row && row.getIdentifier().toString().equals("Row"))
            rendered.add(string(row.getArguments().get(0)));
    }

    private void storageRow(String key) {
        storage.forEach((id, storageId) -> { if (storageId.equals(key)) rendered.add(id); });
    }

    private void nativePhone(String... names) {
        Nodes scope = new Nodes();
        for (String name : names) scope.scan(methods.getOrDefault(name, List.of()), null);
        for (var call : scope.calls) {
            if (!(call.getMethodSelect() instanceof MemberSelectTree member)) continue;
            if (factory(call) || member.getIdentifier().contentEquals("setPositiveButton")) {
                for (var arg : call.getArguments()) {
                    boundIds(arg);
                    new TreeScanner<Void, Void>() {
                        @Override public Void visitLambdaExpression(LambdaExpressionTree lambda, Void unused) { return null; }
                        @Override public Void visitIdentifier(IdentifierTree name, Void unused) {
                            ExpressionTree value = scope.variables.get(name.getName().toString());
                            if (value != null) boundIds(value);
                            return null;
                        }
                    }.scan(arg, null);
                }
            }
            if (member.getIdentifier().contentEquals("setTag")) {
                ExpressionTree view = member.getExpression();
                boolean clickable = view instanceof IdentifierTree && scope.has(view + ".setOnClickListener");
                if (view instanceof IdentifierTree) view = scope.variables.get(view.toString());
                if (!factory(view) && !clickable && !(view instanceof NewClassTree created && created.getIdentifier().toString().equals("CheckBox"))) continue;
                for (var arg : call.getArguments()) {
                    boundIds(arg instanceof IdentifierTree ? scope.variables.get(arg.toString()) : arg);
                    String tag = string(arg);
                    if (tag.startsWith("phone.about.")) rendered.add(tag.substring(6));
                }
            }
        }
    }

    private static boolean factory(Tree tree) {
        return tree instanceof MethodInvocationTree call && Set.of("a.views.button", "a.views.navigationRow", "a.views.iconButton", "a.views.toggle", "a.views.primaryAction", "a.views.secondaryAction",
                "fieldRow").contains(call.getMethodSelect().toString());
    }

    private void boundIds(Tree tree) {
        for (var binding : nodes(tree).calls("PhoneControls.id")) rendered.add(string(binding.getArguments().get(0)));
    }

    private void phone() {
        for (var bodies : methods.values()) for (Tree body : bodies) {
            for (var call : nodes(body).calls("PhoneControls.id")) {
                String id = string(call.getArguments().get(0));
                if (!id.isEmpty() && !storage.containsKey(id))
                    throw new IllegalStateException("Unpresented Android phone binding: " + id);
            }
        }
        var settings = method("PhoneUi.preferences");
        nativePhone("PhoneUi.preferences");
        if (settings.has("files.render")) {
            nativePhone("PhoneSettingsFiles.render");
            for (var call : method("PhoneSettingsFiles.render").calls("a.views.button"))
                for (var arg : call.getArguments())
                    if (arg instanceof LambdaExpressionTree lambda && nodes(lambda.getBody()).has("confirm"))
                        nativePhone("PhoneSettingsFiles.confirm");
        }
        if (settings.has("about")) nativePhone("PhoneUi.about");
        if (settings.has("appearance.editor")) nativePhone("PhoneAppearance.editor");
        for (var call : settings.calls("control"))
            if (call.getArguments().get(0) instanceof MethodInvocationTree get && get.getMethodSelect().toString().equals("data.controls.get"))
                storageRow(string(get.getArguments().get(0)));
        if (settings.has("appearance.layout")) nativePhone("PhoneAppearance.layout");
        if (settings.has("appearance.editor") && method("MainActivity.renderActions").has("phoneUi.appearance.footer"))
            nativePhone("PhoneAppearance.footer");
        if (settings.has("locationUi.locationEditor")) nativePhone("PhoneLocationUi.locationEditor");
        if (settings.has("locationUi.advancedRow")) nativePhone("PhoneLocationUi.advanced");
        nativePhone("PhoneCalendar.addToday");
        nativePhone("PhoneRadioUi.show");
        nativePhone("PhoneRadioUi.player", "PhoneRadioUi.refresh");
        if (settings.has("audio") && method("PhoneUi.audio").has("PhoneTestUi.render")) nativePhone("PhoneTestUi.render");

        var editors = method("PhoneUi.control");
        if (!method("PhoneUi.block").uses("a.body.addView", "row")
                || !"block()".equals(String.valueOf(editors.variables.get("row"))) || !editors.uses("a.views.toggle", "row") || !editors.uses("number", "row")
                || !editors.uses("a.views.segmentedChoices", "row") || !editors.uses("summary", "row"))
            throw new IllegalStateException("Missing Android phone view construction in the profile editor");
        Set<String> linkedSections = new HashSet<>();
        if (method("PhoneUi.settingsRow").uses("a.views.navigationRow", "group"))
            for (var call : settings.calls("settingsRow")) linkedSections.add(string(call.getArguments().get(2)));
        if (linkedSections.contains("audio") && settings.has("audio")) {
            nativePhone("PhoneUi.audio");
            for (var link : method("PhoneUi.audio").calls("a.views.navigationRow")) {
                if (!link.getArguments().get(0).toString().equals("a.body")
                        || !(link.getArguments().get(link.getArguments().size() - 1) instanceof LambdaExpressionTree action)
                        || !(action.getBody() instanceof MethodInvocationTree open)
                        || !open.getMethodSelect().toString().equals("open")) continue;
                linkedSections.add(string(open.getArguments().get(0)));
            }
        }
        if (linkedSections.contains("tests") && settings.conditions.stream().anyMatch(branch ->
                branch.getCondition().toString().equals("(a.section.equals(\"tests\"))")
                        && nodes(branch.getThenStatement()).calls("PhoneTestUi.render").stream()
                        .anyMatch(call -> call.getArguments().toString().equals("a,a.body,true")))
                && method("PhoneTestUi.render").calls("renderSamples").stream()
                .anyMatch(call -> call.getArguments().toString().equals("a,parent")))
            nativePhone("PhoneTestUi.renderSamples");
        for (var branch : settings.conditions) {
            if (!(branch.getThenStatement() instanceof BlockTree block)) continue;
            var statements = block.getStatements();
            if (statements.isEmpty() || !(statements.get(statements.size() - 1) instanceof ReturnTree)) continue;
            for (var equal : nodes(branch.getCondition()).calls("a.section.equals"))
                linkedSections.remove(string(equal.getArguments().get(0)));
        }
        for (var loop : settings.indexed) {
            if (loop.getCondition().toString().equals("i < rows.length()") && loop.getStatement().toString().equals("control(data.controls.get(rows.getString(i)));")
                    && settings.variables.get("rows") != null && settings.variables.get("rows").toString().contains("getJSONObject(\"settingsRows\").optJSONArray(a.section)")) {
                sections.forEach((id, section) -> { if (linkedSections.contains(section)) rendered.add(id); });
            }
        }
        if (settings.has("a.languageChoices") && method("MainActivity.languageChoices").has("views.segmentedChoices"))
            for (var call : method("MainActivity.languageChoices").calls("PhoneControls.id")) rendered.add(string(call.getArguments().get(0)));
        if (settings.has("audio") && method("PhoneUi.audio").calls("settingsRow").stream().anyMatch(c -> string(c.getArguments().get(2)).equals("offsets")))
            nativePhone("PhoneUi.settingsRow");
        for (String page : List.of("audio", "health", "about")) if (settings.has(page))
            for (var call : method("PhoneUi." + page).calls("control"))
                if (call.getArguments().get(0) instanceof MethodInvocationTree get && get.getMethodSelect().toString().equals("data.controls.get"))
                    storageRow(string(get.getArguments().get(0)));
        for (var loop : settings.loops)
            if (loop.getStatement().toString().equals("control(data.controls.get(id));")) strings(loop.getExpression()).forEach(this::storageRow);
        for (var loop : settings.indexed) {
            if (!completePrayerLoop(loop, "PhoneStore.PRAYERS.length") || !(loop.getStatement() instanceof BlockTree block)
                    || block.getStatements().size() != 3 || !(block.getStatements().get(2) instanceof IfTree reset)
                    || !reset.getCondition().toString().equals("(data.controls.containsKey(id))")
                    || !reset.getThenStatement().toString().equals("reset.put(id, \"0\");")
                    || !(block.getStatements().get(0) instanceof VariableTree key)
                    || !key.getName().contentEquals("id") || !(key.getInitializer() instanceof ConditionalExpressionTree id)
                    || !id.getCondition().toString().equals("i == 1")
                    || !(block.getStatements().get(1) instanceof ExpressionStatementTree statement)
                    || !(statement.getExpression() instanceof MethodInvocationTree call)
                    || !call.getMethodSelect().toString().equals("control")
                    || !call.getArguments().get(0).toString().equals("data.controls.get(id)")) continue;
            if (prayers.equals(List.of("fajr", "sunrise", "dhuhr", "asr", "maghrib", "isha"))) {
                storageRow(string(id.getTrueExpression()));
                if (id.getFalseExpression().toString().equals("\"call.\" + PhoneStore.PRAYERS[i] + \".offset\""))
                    for (String prayer : prayers) storageRow("call." + prayer + ".offset");
            }
        }
        if (settings.has("prayerEditor")) for (var loop : method("PhoneUi.prayerEditor").loops) {
            if (strings(loop.getExpression()).contains("voice") && nodes(loop.getStatement()).calls("control").stream()
                    .anyMatch(c -> c.getArguments().get(0).toString().equals("data.controls.get(base + suffix)"))) rendered.add("reminders.fajr-voice");
        }
        if (settings.has("appearance.editor")) {
            var appearance = method("PhoneAppearance.editor");
            for (var branch : appearance.cases) {
                if (branch.getExpressions().isEmpty()) continue;
                Nodes body = nodes(branch);
                if (body.has("picker.row") || body.has("a.views.button")) rendered.add(string(branch.getExpressions().get(0)));
            }
        }
        if (settings.has("appearance.layout")) {
            var layout = method("PhoneAppearance.layout");
            for (var call : layout.calls("a.phoneUi.control"))
                if (call.getArguments().get(0) instanceof MethodInvocationTree get
                        && get.getMethodSelect().toString().equals("a.phoneUi.data.controls.get"))
                    storageRow(string(get.getArguments().get(0)));
            for (var loop : layout.loops) {
                if (loop.getVariable().getName().contentEquals("id") && loop.getStatement() instanceof BlockTree block
                        && !block.getStatements().isEmpty() && block.getStatements().get(0).toString()
                        .equals("a.phoneUi.control(a.phoneUi.data.controls.get(id));"))
                    strings(loop.getExpression()).forEach(this::storageRow);
            }
        }
    }
}

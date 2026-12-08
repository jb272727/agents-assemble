package massim.javaagents.agents;

import eis.iilang.*;

import java.util.*;

import static massim.javaagents.agents.LocalMap.Point;

/** The current EIS snapshot; role definitions and the current role have different arities. */
final class Observation {
    record RoleInfo(int vision, Set<String> actions, List<Integer> speeds, int clearRange) {
        int maximumSpeed() { return speeds.stream().mapToInt(Integer::intValue).max().orElse(1); }
        int speed(int blocks) { return speeds.isEmpty() ? 1 : speeds.get(Math.min(blocks, speeds.size() - 1)); }
    }
    record Thing(Point position, String type, String details) {}
    record Requirement(Point offset, String blockType) {}
    record Task(String name, int deadline, int reward, List<Requirement> requirements) {
        Task { requirements = List.copyOf(requirements); }
        boolean solo() { return requirements.size() == 1 && offset().distance(Point.ZERO) == 1; }
        Point offset() { return requirements.get(0).offset(); }
        String blockType() { return requirements.get(0).blockType(); }
        Set<Point> shape() {
            Set<Point> result = new HashSet<>();
            requirements.forEach(r -> result.add(r.offset()));
            return Set.copyOf(result);
        }
    }

    long actionId = -1;
    long timestamp = -1, actionDeadline = -1;
    int step = -1;
    int totalSteps = -1;
    long score;
    int energy;
    boolean deactivated;
    boolean ended;
    String role = "default";
    String team = "";
    String entityName = "";
    int teamSize;
    String lastAction = "";
    String lastResult = "";
    List<String> lastParams = List.of();
    final Map<String, RoleInfo> roles = new HashMap<>();
    final List<Thing> things = new ArrayList<>();
    final List<Task> tasks = new ArrayList<>();
    final Set<Point> attached = new HashSet<>();
    final Set<Point> roleZones = new HashSet<>();
    final Set<Point> goalZones = new HashSet<>();

    Observation(List<Percept> percepts) {
        for (Percept percept : percepts) {
            List<Parameter> p = percept.getParameters();
            switch (percept.getName()) {
                case "actionID" -> actionId = number(p.get(0)).longValue();
                case "timestamp" -> timestamp = number(p.get(0)).longValue();
                case "deadline" -> actionDeadline = number(p.get(0)).longValue();
                case "step" -> step = number(p.get(0)).intValue();
                case "steps" -> totalSteps = number(p.get(0)).intValue();
                case "score" -> score = number(p.get(0)).longValue();
                case "energy" -> energy = number(p.get(0)).intValue();
                case "deactivated" -> deactivated = value(p.get(0)).equals("true");
                case "team" -> team = value(p.get(0));
                case "name" -> entityName = value(p.get(0));
                case "teamSize" -> teamSize = number(p.get(0)).intValue();
                case "simEnd", "bye" -> ended = true;
                case "lastAction" -> lastAction = value(p.get(0));
                case "lastActionResult" -> lastResult = value(p.get(0));
                case "lastActionParams" -> {
                    List<String> params = new ArrayList<>();
                    for (Parameter param : (ParameterList) p.get(0)) params.add(value(param));
                    lastParams = params;
                }
                case "role" -> {
                    if (p.size() == 1) role = value(p.get(0));
                    else if (p.size() == 6) {
                        Set<String> actions = new HashSet<>();
                        for (Parameter action : (ParameterList) p.get(2)) actions.add(value(action));
                        List<Integer> speeds = new ArrayList<>();
                        for (Parameter speed : (ParameterList) p.get(3)) {
                            speeds.add(number(speed).intValue());
                        }
                        roles.put(value(p.get(0)), new RoleInfo(number(p.get(1)).intValue(), Set.copyOf(actions), List.copyOf(speeds), number(p.get(5)).intValue()));
                    }
                }
                case "thing" -> things.add(new Thing(point(p), value(p.get(2)), value(p.get(3))));
                case "attached" -> attached.add(point(p));
                case "roleZone" -> roleZones.add(point(p));
                case "goalZone" -> goalZones.add(point(p));
                case "task" -> {
                    ParameterList requirements = (ParameterList) p.get(3);
                    List<Requirement> shape = new ArrayList<>();
                    for (Parameter parameter : requirements) {
                        if (parameter instanceof Function requirement) {
                            List<Parameter> r = requirement.getParameters();
                            shape.add(new Requirement(point(r), value(r.get(2))));
                        }
                    }
                    shape.sort(Comparator.comparingInt((Requirement r) -> r.offset().x())
                            .thenComparingInt(r -> r.offset().y()).thenComparing(Requirement::blockType));
                    if (!shape.isEmpty()) tasks.add(new Task(value(p.get(0)), number(p.get(1)).intValue(),
                            number(p.get(2)).intValue(), shape));
                }
                default -> { }
            }
        }
        tasks.sort(Comparator.comparing(Task::name));
    }

    int vision() {
        RoleInfo info = roles.get(role);
        return info == null ? 5 : info.vision();
    }

    int remainingTurns() { return totalSteps > 0 ? Math.max(0, totalSteps - step) : Integer.MAX_VALUE; }
    int taskDeadline(Task task) { return totalSteps > 0 ? Math.min(task.deadline(), totalSteps - 1) : task.deadline(); }

    /** Work allowances may never extend a real server action deadline. */
    long planningDeadline(long wallBudgetNanos) {
        long result = LocalMap.planningDeadline(wallBudgetNanos);
        if (actionDeadline > 0) {
            long millis = Math.max(0, actionDeadline - System.currentTimeMillis() - 50);
            long remaining = Math.min(millis, 60_000) * 1_000_000L;
            result = Math.min(result, System.nanoTime() + remaining);
        }
        return result;
    }

    boolean can(String action) {
        RoleInfo info = roles.get(role);
        return info != null && info.actions().contains(action);
    }

    int maximumEnemySpeed() {
        return roles.values().stream().mapToInt(RoleInfo::maximumSpeed).max().orElse(3);
    }

    boolean blockAt(Point point) {
        return things.stream().anyMatch(t -> t.position().equals(point) && t.type().equals("block"));
    }

    boolean canDamage(Point enemy) {
        RoleInfo info = roles.get(role);
        return info != null && can("clear") && info.clearRange() > 1 && enemy.distance(Point.ZERO) <= info.clearRange()
                && energy > 2;
    }

    boolean blockAt(Point point, String type) {
        return things.stream().anyMatch(t -> t.position().equals(point)
                && t.type().equals("block") && t.details().equals(type));
    }

    private static Point point(List<Parameter> p) {
        return new Point(number(p.get(0)).intValue(), number(p.get(1)).intValue());
    }

    private static Number number(Parameter parameter) {
        return ((Numeral) parameter).getValue();
    }

    static String value(Parameter parameter) {
        if (parameter instanceof Numeral numeral) return numeral.getValue().toString();
        return parameter instanceof Identifier id ? id.getValue() : parameter.toString();
    }
}

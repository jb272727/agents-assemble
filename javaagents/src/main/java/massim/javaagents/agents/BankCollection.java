package massim.javaagents.agents;

import eis.iilang.*;
import java.util.*;
import static massim.javaagents.agents.LocalMap.*;

/** One customer per shell tile; attach only after the donor confirms its own successful detach. */
final class BankCollection {
    private final Agent owner;
    private String donor, token, status = "";
    private Point tile;
    private int started, sequence;
    BankCollection(Agent owner) { this.owner = owner; }
    void reset() {
        if (donor != null && owner.isTeammate(donor)) owner.sendMessage(new Percept("turtleCancel", new Identifier(token)), donor, owner.getName());
        collected();
    }
    void collected() { donor = token = null; tile = null; status = ""; owner.turtles().releaseCustomer(owner); }
    boolean pending(LocalMap map, Point source) { return donor != null && map.sameTile(tile, source); }
    void receive(Percept message, String sender) {
        List<Parameter> p = message.getParameters();
        if (message.getName().equals("turtleBlockStatus") && p.size() == 5 && sender.equals(donor)
                && owner.isTeammate(sender) && Observation.value(p.get(0)).equals(token)) status = Observation.value(p.get(1));
    }
    boolean failed(int step) {
        return donor != null && (step - started > 8 || Set.of("cancelled", "not_ready", "unavailable", "invalid_tile", "rebuilt").contains(status));
    }
    /** null permits normal collection/travel. The caller supplies the selected shell tile. */
    Action acquire(Observation o, LocalMap map, Point position, Point source) {
        TurtleTeam.Bank bank = map.bankAt(source);
        if (bank == null) { if (donor != null) reset(); return null; }
        if (donor != null && (!donor.equals(bank.owner()) || !map.sameTile(tile, source))) reset();
        if (donor == null) {
            if (!bank.ready() || !owner.turtles().reserveCustomer(owner, bank.owner(), map, source)) return new Action("skip");
            donor = bank.owner(); tile = source; token = owner.getName() + "/bank/" + (++sequence); started = o.step; status = "";
        }
        if (!owner.turtles().reserveCustomer(owner, bank.owner(), map, source)) { reset(); return new Action("skip"); }
        if (failed(o.step)) { reset(); return new Action("skip"); }
        Point shell = map.relative(bank.position(), tile);
        if (shell.distance(Point.ZERO) != 1) { reset(); return new Action("skip"); }
        owner.sendMessage(TurtleMessages.requestBlock(token, shell.x(), shell.y()), donor, owner.getName());
        Point offset = map.relative(position, tile);
        if (offset.distance(Point.ZERO) != 1) return null; // Detachment overlaps approach travel.
        if (!status.equals("released") || bank.donation() == null || !bank.customer().equals(owner.getName())
                || !map.sameTile(bank.donation(), tile)) return new Action("skip");
        if (map.banks().stream().anyMatch(b -> !b.owner().equals(donor)
                && b.shell().stream().anyMatch(p -> map.sameTile(b.position().add(p), tile)))) return new Action("skip");
        // Snapshot must also show the released block, with no remaining shared attachment.
        if (o.blockAt(offset, bank.type()) && !o.attached.contains(offset))
            return new Action("attach", new Identifier(Direction.toward(offset).name));
        return new Action("skip");
    }
}

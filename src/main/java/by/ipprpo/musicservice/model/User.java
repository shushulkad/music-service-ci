package by.ipprpo.musicservice.model;

public class User {
    private int id;
    private String name;
    private String qualityPreference = "STANDARD";

    public User(int id, String name) {
        this.id = id;
        this.name = name;
    }

    public int getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getQualityPreference() {
        return qualityPreference;
    }

    public void setQualityPreference(String qualityPreference) {
        this.qualityPreference = qualityPreference;
    }

    @Override
    public String toString() {
        return name + " (ID: " + id + ", quality: " + qualityPreference + ")";
    }
}
